import { api, element } from './common.js';
import { renderMarkdown } from './markdown.js';

const title = document.getElementById('title');
try {
  // The token is after the # so that it never appears in server logs.
  const shared = await api('GET', `/api/shared/${encodeURIComponent(location.hash.slice(1))}`);
  title.textContent = shared.title;
  document.title = shared.title;
  document.getElementById('messages').append(...shared.messages.map(message =>
    element('article', { className: `message ${message.role.toLowerCase()}` },
      element('div', { className: 'text' },
        message.role === 'USER' ? message.content : renderMarkdown(message.content)))));
} catch (error) {
  title.textContent = error.message;
}
