package com.simplejavaagent.knowledge;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.apache.tika.Tika;
import org.apache.tika.io.TikaInputStream;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.tokenizer.JTokkitTokenCountEstimator;
import org.springframework.ai.tokenizer.TokenCountEstimator;
import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Collects the tables of an Excel file while Tika reads it. When a table is split, each passage gets the names of the
 * sheet and of the columns, because the numbers further down mean nothing without them.
 */
class Workbook extends DefaultHandler {

    private static final TokenCountEstimator TOKENS = new JTokkitTokenCountEstimator();
    /** Rows that are looked at to find out how wide a table is. */
    private static final int SAMPLE = 20;

    private static final class Sheet {

        private String name = "";
        private final List<List<String>> rows = new ArrayList<>();
    }

    private final List<Sheet> sheets = new ArrayList<>();
    private final StringBuilder text = new StringBuilder();
    /** Text outside of the tables, such as comments. */
    private final StringBuilder notes = new StringBuilder();
    private List<String> row;
    private long size;

    static boolean isExcel(byte[] file) throws IOException {
        try (TikaInputStream stream = TikaInputStream.get(file)) {
            String type = new Tika().detect(stream);
            return type.startsWith("application/vnd.openxmlformats-officedocument.spreadsheetml")
                    || type.startsWith("application/vnd.ms-excel");
        }
    }

    @Override
    public void startElement(String uri, String tag, String qualifiedName, Attributes attributes) {
        switch (tag) {
            case "h1", "table" -> {
                keepNotes();
                if (tag.equals("h1") || sheets.isEmpty()) {
                    sheets.add(new Sheet());
                }
            }
            case "tr" -> row = new ArrayList<>();
            case "td", "th" -> text.setLength(0);
            default -> { }
        }
    }

    @Override
    public void characters(char[] characters, int start, int length) throws SAXException {
        size += length;
        if (size > TikaDocumentReader.DEFAULT_MAX_CHARACTERS) { // As for other files.
            throw new SAXException("The file has too much text");
        }
        text.append(characters, start, length);
    }

    @Override
    public void ignorableWhitespace(char[] characters, int start, int length) throws SAXException {
        characters(characters, start, length);
    }

    @Override
    public void endElement(String uri, String tag, String qualifiedName) {
        switch (tag) {
            case "h1" -> sheets.getLast().name = takeText();
            case "td", "th" -> {
                String cell = takeText();
                if (row != null) {
                    row.add(cell);
                }
            }
            case "tr" -> {
                if (row != null && row.stream().anyMatch(cell -> !cell.isEmpty())) {
                    sheets.getLast().rows.add(row);
                }
                row = null;
                text.setLength(0);
            }
            case "p", "div", "body" -> {
                if (row == null) {
                    keepNotes();
                }
            }
            case "title" -> text.setLength(0); // Of the file, which is often left over from another one.
            default -> { }
        }
    }

    private String takeText() {
        String taken = text.toString().replace("\0", "").replaceAll("\\s+", " ").strip();
        text.setLength(0);
        return taken;
    }

    private void keepNotes() {
        String note = takeText();
        if (!note.isEmpty()) {
            notes.append(note).append('\n');
        }
    }

    /**
     * @param maxTokens size of a passage
     * @param splitter  for texts without rows, and rows that are too long
     */
    List<String> passages(int maxTokens, Function<String, List<String>> splitter) {
        List<String> passages = new ArrayList<>();
        for (Sheet sheet : sheets) {
            addTable(sheet, maxTokens, splitter, passages);
        }
        passages.addAll(splitter.apply(notes.toString()));
        return passages;
    }

    private static void addTable(Sheet sheet, int maxTokens, Function<String, List<String>> splitter,
            List<String> passages) {
        if (sheet.rows.isEmpty()) {
            return;
        }
        List<String> lines = sheet.rows.stream().map(cells -> String.join("\t", cells).stripTrailing()).toList();
        String name = sheet.name.isEmpty() ? "" : sheet.name + "\n";
        int header = header(sheet.rows);
        // The names of the columns, and titles above them.
        String repeated = name + String.join("\n", lines.subList(0, header + 1)) + (header < 0 ? "" : "\n");
        if (TOKENS.estimate(repeated) > maxTokens / 2) { // It would leave too little room for the rows.
            repeated = name;
            header = -1;
        }
        int room = maxTokens - TOKENS.estimate(repeated);
        StringBuilder passage = new StringBuilder();
        int used = 0;
        for (String line : lines.subList(header + 1, lines.size())) {
            int tokens = TOKENS.estimate(line) + 1;
            if (used > 0 && used + tokens > room) {
                passages.add((repeated + passage).stripTrailing());
                passage.setLength(0);
                used = 0;
            }
            if (tokens > room) {
                for (String part : splitter.apply(line)) {
                    passages.add(repeated + part);
                }
            } else {
                passage.append(line).append('\n');
                used += tokens;
            }
        }
        if (used > 0 || header == lines.size() - 1) {
            passages.add((repeated + passage).stripTrailing());
        }
    }

    /** The row with the names of the columns, or -1: the first one that is about as wide as the table, if it has words. */
    private static int header(List<List<String>> rows) {
        List<List<String>> sample = rows.subList(0, Math.min(SAMPLE, rows.size()));
        long width = sample.stream().mapToLong(Workbook::filled).max().orElse(0);
        for (int i = 0; i < sample.size(); i++) {
            long filled = filled(sample.get(i));
            if (filled > 1 && filled * 2 >= width) {
                long names = sample.get(i).stream().filter(Workbook::isName).count();
                return names * 2 > filled ? i : -1;
            }
        }
        return -1;
    }

    private static long filled(List<String> row) {
        return row.stream().filter(cell -> !cell.isEmpty()).count();
    }

    private static boolean isName(String cell) {
        return cell.chars().anyMatch(Character::isLetter) || cell.matches("(19|20)\\d\\d"); // Years are names too.
    }
}
