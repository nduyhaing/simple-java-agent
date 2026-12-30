import { api, element, showPictures } from './common.js';
import { renderMarkdown } from './markdown.js';

const title = document.getElementById('title');
try {
  // The token is after the # so that it never appears in server logs.
  const address = `/api/shared/${encodeURIComponent(location.hash.slice(1))}`;
  const shared = await api('GET', address);
  title.textContent = shared.title;
  document.title = shared.title;
  document.getElementById('messages').append(...shared.messages.map(message =>
    element('article', { className: `message ${message.role.toLowerCase()}` },
      showPictures(message.pictures.map(picture => `${address}/pictures/${picture}`)),
      element('div', { className: 'text' },
        message.role === 'USER' ? message.content : renderMarkdown(message.content)))));
} catch (error) {
  title.textContent = error.message;
}
