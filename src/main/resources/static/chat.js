import { api, element, request, showAvatar, showForm, showPictures } from './common.js';
import { renderMarkdown } from './markdown.js';

const find = id => document.getElementById(id);
const messages = find('messages');
const question = find('question');
const send = find('send');
const MAX_PICTURES = 4;
const MAX_PICTURE_BYTES = 5_000_000;
const MAX_PICTURE_SIDE = 1024; // Local models need far longer for larger pictures.

let agents = []; // Those people can chat with.
let conversations = [];
let current = null; // The open conversation, or null for a new one.
let running = null; // Stops the answer that is being written.
let attached = []; // Pictures for the next question, as { blob, url }.

/** Loads agents and conversations; the open conversation stays open. */
export async function startChat() {
  agents = await api('GET', '/api/agents');
  const chosen = find('agent').value;
  find('agent').replaceChildren(...agents.map(agent =>
    element('option', { value: agent.id, textContent: agent.name, title: agent.description })));
  if (agents.some(agent => agent.id === chosen)) find('agent').value = chosen;
  showAgent();
  await loadConversations();
  if (!current) open(null);
}

/** Shows the picture of the chosen agent next to its name. */
function showAgent() {
  const agent = agents.find(({ id }) => id === find('agent').value);
  find('agent-avatar').replaceChildren(agent ? showAvatar(agent) : '');
}

/** Says who wrote an answer, unless the agent is gone or off. */
function sender(agentId) {
  const agent = agents.find(({ id }) => id === agentId);
  return agent ? element('div', { className: 'agent-name' }, showAvatar(agent), agent.name) : '';
}

async function loadConversations() {
  conversations = await api('GET', '/api/conversations');
  current = current && conversations.find(conversation => conversation.id === current.id);
  showConversations();
}

function showConversations() {
  find('conversations').replaceChildren(...conversations.map(conversation =>
    element('button', {
      textContent: conversation.title,
      title: conversation.title,
      className: conversation.id === current?.id ? 'current' : '',
      onclick: () => open(conversation),
    })));
  find('chat-title').textContent = current?.title ?? '';
  for (const id of ['rename', 'share', 'delete']) find(id).hidden = !current;
  if (current?.agentId) find('agent').value = current.agentId;
  showAgent();
  find('agent').disabled = Boolean(current); // A conversation keeps its agent.
}

async function open(conversation) {
  running?.abort();
  current = conversation;
  showConversations();
  messages.replaceChildren();
  if (conversation) {
    const stored = await api('GET', `/api/conversations/${conversation.id}/messages`);
    if (current !== conversation) return; // Another one was opened in the meantime.
    messages.replaceChildren(...stored.map(showMessage));
    messages.scrollTop = messages.scrollHeight;
  }
  question.focus();
}

function showMessage({ id, role, content, reaction, pictures }) {
  if (role === 'USER') {
    return showQuestion(content, pictures.map(picture => `/api/pictures/${picture}`));
  }
  return element('article', { className: 'message assistant' }, sender(current.agentId),
    element('div', { className: 'text' }, renderMarkdown(content)), reactions(id, content, reaction));
}

function showQuestion(content, addresses) {
  return element('article', { className: 'message user' }, showPictures(addresses),
    element('div', { className: 'text', textContent: content }));
}

function reactions(messageId, content, reaction) {
  const button = (value, symbol, label) => element('button', {
    textContent: symbol, title: label, ariaLabel: label, ariaPressed: String(reaction === value),
    onclick: async () => {
      reaction = reaction === value ? null : value;
      await api('PUT', `/api/messages/${messageId}/reaction`, { reaction });
      bar.replaceWith(reactions(messageId, content, reaction));
    },
  });
  const bar = element('div', { className: 'reactions' },
    button('LIKE', '👍', 'Good answer'), button('DISLIKE', '👎', 'Bad answer'),
    element('button', { textContent: 'Copy', onclick: () => navigator.clipboard.writeText(content) }));
  return bar;
}

async function ask(text, pictures) {
  const controller = running = new AbortController();
  send.textContent = 'Stop';
  const activity = element('div', { className: 'activity', textContent: 'Thinking…' });
  const answer = element('div', { className: 'text' });
  const article = element('article', { className: 'message assistant' }, sender(find('agent').value), activity, answer);
  messages.append(showQuestion(text, pictures.map(picture => picture.url)), article);
  messages.scrollTop = messages.scrollHeight;

  let written = '';
  const notes = [];
  const note = value => {
    if (!notes.includes(value)) notes.push(value);
    activity.textContent = notes.join(' · ');
  };
  const handlers = {
    started({ conversationId, title }) {
      if (current) return;
      current = { id: conversationId, title, agentId: find('agent').value };
      conversations.unshift(current);
      showConversations();
    },
    notice: ({ text }) => note(text),
    sources: ({ documents }) => note(`Read ${documents.join(', ')}`),
    tool: ({ name }) => note(`Used ${name}`),
    token({ text }) {
      if (!written && !notes.length) activity.textContent = '';
      written += text;
      const atEnd = messages.scrollHeight - messages.scrollTop - messages.clientHeight < 80;
      answer.replaceChildren(renderMarkdown(written));
      if (atEnd) messages.scrollTop = messages.scrollHeight;
    },
    done({ messageId }) {
      finish(); // A title may still follow, but the next question can be asked.
      if (messageId) article.append(reactions(messageId, written, null));
      else note('The model gave no answer');
    },
    titled({ conversationId, title }) {
      const conversation = conversations.find(({ id }) => id === conversationId);
      if (!conversation) return;
      conversation.title = title;
      showConversations();
    },
    failed: ({ message }) => article.append(element('p', { className: 'error', textContent: message })),
  };

  const finish = () => {
    if (running !== controller) return;
    running = null;
    send.textContent = 'Send';
  };
  const form = new FormData();
  form.append(current ? 'conversationId' : 'agentId', current?.id ?? find('agent').value);
  form.append('message', text);
  for (const { blob } of pictures) form.append('pictures', blob, 'picture');

  try {
    const response = await request('POST', '/api/chat', { form, signal: controller.signal });
    for await (const { name, data } of readEvents(response.body)) handlers[name]?.(data);
  } catch (error) {
    if (controller.signal.aborted) note('Stopped');
    else article.append(element('p', { className: 'error', textContent: error.message }));
  } finally {
    if (activity.textContent === 'Thinking…') activity.textContent = '';
    finish();
  }
}

/** Reads server-sent events from a response. EventSource cannot be used because it only sends GET requests. */
async function* readEvents(body) {
  const reader = body.pipeThrough(new TextDecoderStream()).getReader();
  let buffer = '';
  for (;;) {
    const { done, value } = await reader.read();
    if (done) return;
    buffer += value;
    const events = buffer.split('\n\n');
    buffer = events.pop();
    for (const event of events) {
      const field = key => event.split('\n').filter(line => line.startsWith(`${key}:`))
        .map(line => line.slice(key.length + 1)).join('\n');
      yield { name: field('event').trim(), data: JSON.parse(field('data')) };
    }
  }
}

async function attach(files) {
  for (const file of files) {
    if (attached.length === MAX_PICTURES) {
      alert(`You can attach up to ${MAX_PICTURES} pictures.`);
      break;
    }
    try {
      const blob = await shrink(file);
      attached.push({ blob, url: URL.createObjectURL(blob) });
    } catch {
      alert(`${file.name} is not a picture that can be attached.`);
    }
  }
  showAttached();
}

/** Makes large pictures smaller, so that photos from a phone fit too. */
async function shrink(file) {
  const bitmap = await createImageBitmap(file);
  const scale = MAX_PICTURE_SIDE / Math.max(bitmap.width, bitmap.height);
  if (scale >= 1 && file.size <= MAX_PICTURE_BYTES) return file;
  const canvas = element('canvas', {
    width: Math.max(1, Math.round(bitmap.width * Math.min(scale, 1))),
    height: Math.max(1, Math.round(bitmap.height * Math.min(scale, 1))),
  });
  const context = canvas.getContext('2d');
  context.fillStyle = '#fff'; // JPEG has no transparency.
  context.fillRect(0, 0, canvas.width, canvas.height);
  context.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
  return new Promise((resolve, reject) =>
    canvas.toBlob(blob => blob ? resolve(blob) : reject(new Error('Cannot shrink the picture')), 'image/jpeg', 0.9));
}

function showAttached() {
  find('attached').hidden = !attached.length;
  find('attached').replaceChildren(...attached.map(picture =>
    element('button', {
      type: 'button', title: 'Remove', ariaLabel: 'Remove picture',
      onclick: () => {
        attached = attached.filter(other => other !== picture);
        URL.revokeObjectURL(picture.url);
        showAttached();
      },
    }, element('img', { src: picture.url, alt: '' }))));
}

find('agent').onchange = showAgent;

find('attach').onclick = () => find('picker').click();

find('picker').onchange = async event => {
  await attach([...event.target.files]);
  event.target.value = ''; // Lets the same file be picked again.
  question.focus();
};

question.onpaste = event => {
  const files = [...event.clipboardData.files].filter(file => file.type.startsWith('image/'));
  if (!files.length) return;
  event.preventDefault();
  attach(files);
};

find('composer').onsubmit = event => {
  event.preventDefault();
  if (running) {
    running.abort();
    return;
  }
  const text = question.value.trim();
  if (!text) {
    if (attached.length) question.placeholder = 'Ask something about the picture';
    return;
  }
  const pictures = attached;
  attached = [];
  showAttached();
  question.value = '';
  ask(text, pictures);
};

question.onkeydown = event => {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault();
    if (!running) find('composer').requestSubmit();
  }
};

find('new-chat').onclick = () => {
  find('admin').hidden = true;
  find('chat').hidden = false;
  open(null);
};

find('rename').onclick = () => showForm('Rename chat', [{ name: 'title', label: 'Title', required: true, maxLength: 200 }],
  current, async ({ title }) => {
    await api('PUT', `/api/conversations/${current.id}`, { title });
    await loadConversations();
  });

find('share').onclick = () => showForm('Share chat', [{
  name: 'days', label: 'Days until the link expires', type: 'number', min: 1, max: 365, required: true,
  hint: 'Anyone with the link can read the chat as it is now.',
}], { days: 7 }, async ({ days }) => {
  const { id } = current;
  const { token } = await api('POST', `/api/conversations/${id}/share`, { days });
  const link = `${location.origin}/shared.html#${token}`;
  const dialog = element('dialog', { onclose: () => dialog.remove() },
    element('h2', { textContent: 'Link to this chat' }),
    element('input', { value: link, readOnly: true, onfocus: event => event.target.select() }),
    element('div', { className: 'buttons' },
      element('button', {
        textContent: 'Withdraw all links',
        onclick: async () => { await api('DELETE', `/api/conversations/${id}/share`); dialog.close(); },
      }),
      element('button', { className: 'primary', textContent: 'Close', onclick: () => dialog.close() })));
  document.body.append(dialog);
  dialog.showModal();
});

find('delete').onclick = async () => {
  if (!confirm(`Delete "${current.title}"?`)) return;
  running?.abort();
  await api('DELETE', `/api/conversations/${current.id}`);
  current = null;
  await loadConversations();
  open(null);
};
