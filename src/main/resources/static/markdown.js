/**
 * Turns the Markdown that models usually write into page elements. It only ever creates text nodes and a fixed
 * set of elements, so text from a model or a document cannot inject HTML.
 */
export function renderMarkdown(source) {
  const result = document.createDocumentFragment();
  const lines = source.split('\n');
  let index = 0;

  while (index < lines.length) {
    const line = lines[index];
    let match;
    if ((match = line.match(/^\s*```/))) {
      const code = [];
      for (index++; index < lines.length && !/^\s*```/.test(lines[index]); index++) code.push(lines[index]);
      index++;
      const block = document.createElement('pre');
      block.append(Object.assign(document.createElement('code'), { textContent: code.join('\n') }));
      result.append(block);
    } else if ((match = line.match(/^(#{1,6})\s+(.*)/))) {
      result.append(inline(`h${Math.min(match[1].length + 2, 6)}`, match[2]));
      index++;
    } else if (isListItem(line)) {
      const ordered = /^\s*\d/.test(line);
      const list = document.createElement(ordered ? 'ol' : 'ul');
      if (ordered) list.start = parseInt(line, 10);
      for (; index < lines.length && isListItem(lines[index]) && /^\s*\d/.test(lines[index]) === ordered; index++) {
        list.append(inline('li', lines[index].replace(/^\s*(?:[-*+]|\d+[.)])\s+/, '')));
      }
      result.append(list);
    } else if (isTableRow(line) && /^\s*\|?[\s:|-]+$/.test(lines[index + 1] ?? '') && lines[index + 1].includes('-')) {
      const table = document.createElement('table');
      table.append(row('th', line));
      for (index += 2; index < lines.length && isTableRow(lines[index]); index++) table.append(row('td', lines[index]));
      result.append(table);
    } else if (line.trim() === '') {
      index++;
    } else {
      const paragraph = [line];
      for (index++; index < lines.length && isPlain(lines[index]); index++) paragraph.push(lines[index]);
      result.append(inline('p', paragraph.join('\n')));
    }
  }
  return result;
}

const isListItem = line => /^\s*(?:[-*+]|\d+[.)])\s+/.test(line);
const isTableRow = line => /^\s*\|.*\|\s*$/.test(line);
const isPlain = line => line.trim() !== '' && !isListItem(line) && !isTableRow(line) && !/^\s*```|^#{1,6}\s/.test(line);

function row(cellTag, line) {
  const node = document.createElement('tr');
  node.append(...line.trim().slice(1, -1).split('|').map(cell => inline(cellTag, cell.trim())));
  return node;
}

/** Handles `code`, **bold**, *italic* and [links](https://...) inside a line. */
function inline(tag, text) {
  const node = document.createElement(tag);
  const pattern = /`([^`]+)`|\*\*([^*]+)\*\*|\*([^*\s][^*]*)\*|\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)/g;
  let end = 0;
  for (const match of text.matchAll(pattern)) {
    node.append(text.slice(end, match.index));
    const [whole, code, bold, italic, label, url] = match;
    const child = document.createElement(code ? 'code' : bold ? 'strong' : italic ? 'em' : 'a');
    child.textContent = code ?? bold ?? italic ?? label;
    if (url) Object.assign(child, { href: url, target: '_blank', rel: 'noopener noreferrer' });
    node.append(child);
    end = match.index + whole.length;
  }
  node.append(text.slice(end));
  return node;
}
