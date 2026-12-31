package com.simplejavaagent.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.simplejavaagent.knowledge.DocumentReader.Text;
import com.simplejavaagent.knowledge.PublicWeb.Page;
import com.simplejavaagent.knowledge.StoredDocument.Source;
import com.simplejavaagent.knowledge.StoredDocument.Status;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.junit.jupiter.api.Test;

class DocumentReaderTest {

    private final DocumentRepository documents = mock();
    private final PublicWeb web = mock();
    private final DocumentReader reader = new DocumentReader(documents, web, 400);

    @Test
    void readsTheMainTextOfAWebPage() throws IOException {
        StoredDocument document = document(Source.WEB_PAGE);
        given(web.get(document.address())).willReturn(page("text/html", """
                <html><head><title>Opening hours</title></head><body><nav>Menu</nav>
                <main><h1>Shop</h1><p>Open from nine to five.</p><script>track()</script></main>
                <footer>Imprint</footer></body></html>"""));

        Text text = reader.read(document);

        assertThat(text.title()).isEqualTo("Opening hours");
        assertThat(String.join("\n", text.passages())).contains("Shop", "nine to five")
                .doesNotContain("Menu", "track", "Imprint");
    }

    @Test
    void readsWordFiles() throws IOException {
        assertThat(read(Source.FILE, wordFile("Every employee gets 27 days."))).singleElement()
                .asString().contains("Every employee gets 27 days.");
    }

    @Test
    void repeatsTheNamesOfColumnsInLongTables() throws IOException {
        var file = new HSSFWorkbook();
        var stock = file.createSheet("Stock");
        addRow(stock, "Stock of the shop");
        addRow(stock, "Code", "Product", "", "Price");
        for (int i = 0; i < 100; i++) {
            addRow(stock, "A-" + i, "Chair\nnumber " + i, "", 1000 + i);
        }
        addRow(file.createSheet("Suppliers"), "Name", "Days");
        addRow(file.getSheet("Suppliers"), "Example Ltd", 9);
        file.createSheet("Empty");

        for (byte[] content : List.of(xls(file), xlsx(file))) {
            List<String> passages = read(Source.FILE, content);

            assertThat(passages).hasSizeGreaterThan(3).last().isEqualTo("Suppliers\nName\tDays\nExample Ltd\t9");
            assertThat(passages.subList(0, passages.size() - 1))
                    .allSatisfy(passage -> assertThat(passage).startsWith("Stock\nStock of the shop\nCode\tProduct\t\tPrice\nA-")
                            .hasSizeLessThan(2_000));
            assertThat(String.join("\n", passages).lines().filter(line -> line.startsWith("A-"))).hasSize(100)
                    .startsWith("A-0\tChair number 0\t\t1000").endsWith("A-99\tChair number 99\t\t1099");
        }
    }

    @Test
    void takesNoDataForNamesOfColumns() throws IOException {
        var file = new HSSFWorkbook();
        for (int i = 0; i < 300; i++) {
            addRow(file.getNumberOfSheets() == 0 ? file.createSheet("Numbers") : file.getSheetAt(0), i, i * 2, "m");
        }

        assertThat(read(Source.FILE, xlsx(file))).hasSizeGreaterThan(2)
                .allSatisfy(passage -> assertThat(passage).startsWith("Numbers\n"))
                .filteredOn(passage -> passage.contains("\n0\t0\tm")).hasSize(1);
    }

    @Test
    void splitsRowsThatAreTooLong() throws IOException {
        var file = new HSSFWorkbook();
        addRow(file.createSheet("Notes"), "Topic", "Text");
        addRow(file.getSheetAt(0), "Hours", "The shop opens at nine. ".repeat(200));
        addRow(file.getSheetAt(0), "Parking", "Behind the house");

        assertThat(read(Source.FILE, xlsx(file))).hasSizeGreaterThan(3)
                .allSatisfy(passage -> assertThat(passage).startsWith("Notes\nTopic\tText\n"))
                .last().asString().endsWith("Parking\tBehind the house");
    }

    private static void addRow(Sheet sheet, Object... cells) {
        Row row = sheet.createRow(sheet.getPhysicalNumberOfRows());
        for (int i = 0; i < cells.length; i++) {
            if (cells[i] instanceof Integer number) {
                row.createCell(i).setCellValue(number);
            } else if (!cells[i].equals("")) {
                row.createCell(i).setCellValue((String) cells[i]);
            }
        }
    }

    private static byte[] xls(Workbook file) throws IOException {
        var bytes = new ByteArrayOutputStream();
        file.write(bytes);
        return bytes.toByteArray();
    }

    /** The same in the newer format. The app has no library that writes it, only one that reads it. */
    private static byte[] xlsx(Workbook file) throws IOException {
        var types = new StringBuilder();
        var sheets = new StringBuilder();
        var links = new StringBuilder();
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            for (Sheet sheet : file) {
                int number = file.getSheetIndex(sheet) + 1;
                types.append("""
                        <Override PartName="/xl/sheet%d.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                        """.formatted(number));
                sheets.append("<sheet name=\"%s\" sheetId=\"%d\" r:id=\"r%2$d\"/>".formatted(sheet.getSheetName(), number));
                links.append("""
                        <Relationship Id="r%d" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="sheet%1$d.xml"/>
                        """.formatted(number));
                var rows = new StringBuilder();
                for (Row row : sheet) {
                    rows.append("<row r=\"%d\">".formatted(row.getRowNum() + 1));
                    row.forEach(cell -> rows.append(cell.getCellType() == CellType.NUMERIC
                            ? "<c r=\"%s\"><v>%d</v></c>".formatted(cell.getAddress(), (long) cell.getNumericCellValue())
                            : "<c r=\"%s\" t=\"inlineStr\"><is><t>%s</t></is></c>".formatted(cell.getAddress(),
                                    cell.getStringCellValue())));
                    rows.append("</row>");
                }
                add(zip, "xl/sheet" + number + ".xml", """
                        <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                        <sheetData>%s</sheetData></worksheet>""".formatted(rows));
            }
            add(zip, "[Content_Types].xml", """
                    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                    <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                    <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                    %s</Types>""".formatted(types));
            add(zip, "_rels/.rels", """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="r1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
                    </Relationships>""");
            add(zip, "xl/workbook.xml", """
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                    xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>%s</sheets></workbook>
                    """.formatted(sheets));
            add(zip, "xl/_rels/workbook.xml.rels", """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">%s</Relationships>
                    """.formatted(links));
        }
        return bytes.toByteArray();
    }

    @Test
    void readsTextWithoutCharactersTheDatabaseRefuses() throws IOException {
        assertThat(read(Source.TEXT, bytes("Xin chào\0 <b>Huế</b>"))).containsExactly("Xin chào <b>Huế</b>");
    }

    @Test
    void splitsLongTexts() throws IOException {
        assertThat(read(Source.TEXT, bytes("The shop opens at nine. ".repeat(400)))).hasSizeGreaterThan(3);
    }

    @Test
    void explainsWhyADocumentCannotBeRead() {
        assertThatThrownBy(() -> read(Source.TEXT, bytes(" \n"))).isInstanceOf(IOException.class)
                .hasMessage("No text was found");
        assertThatThrownBy(() -> read(Source.FILE, bytes("%PDF-1.7 broken"))).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> reader.read(document(Source.FILE))).hasMessageContaining("Add the document again");
    }

    private List<String> read(Source source, byte[] content) throws IOException {
        StoredDocument document = document(source);
        given(documents.content(document.id())).willReturn(Optional.of(content));
        return reader.read(document).passages();
    }

    private static StoredDocument document(Source source) {
        return new StoredDocument(UUID.randomUUID(), UUID.randomUUID(), "Name", source, "https://example.com/", true,
                Status.WAITING, null, OffsetDateTime.now());
    }

    private static Page page(String type, String content) {
        return new Page(URI.create("https://example.com/"), type, StandardCharsets.UTF_8, bytes(content));
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /** The smallest file that counts as a Word document. */
    private static byte[] wordFile(String text) throws IOException {
        var file = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(file)) {
            add(zip, "[Content_Types].xml", """
                    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                    <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                    <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                    </Types>""");
            add(zip, "_rels/.rels", """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="r1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                    </Relationships>""");
            add(zip, "word/document.xml", """
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                    <w:body><w:p><w:r><w:t>%s</w:t></w:r></w:p></w:body></w:document>""".formatted(text));
        }
        return file.toByteArray();
    }

    private static void add(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes("<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + content));
    }
}
