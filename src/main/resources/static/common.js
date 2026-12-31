/** Creates an element: element('button', { textContent: 'OK', onclick: save }, ...children). */
export function element(tag, properties = {}, ...children) {
  const node = Object.assign(document.createElement(tag), properties);
  node.append(...children);
  return node;
}

/** Shows the picture of an agent, or the first letter of its name. The name itself is always next to it. */
export function showAvatar({ id, name, avatar }) {
  return avatar
    ? element('img', { className: 'avatar', src: `/api/agents/${id}/avatar?${avatar}`, alt: '' })
    : element('span', { className: 'avatar', textContent: [...name][0].toUpperCase(), ariaHidden: 'true' });
}

/** Shows the pictures of a question; each opens in full in a new tab. */
export function showPictures(addresses) {
  return element('div', { className: 'pictures' }, ...addresses.map(address =>
    element('a', { href: address, target: '_blank', rel: 'noopener' },
      element('img', { src: address, alt: 'Attached picture' }))));
}

/** Sends a request with the CSRF token that the server put in a cookie. */
export async function request(method, path, { json, form, signal } = {}) {
  const headers = {};
  const token = document.cookie.match(/(?:^|; )XSRF-TOKEN=([^;]*)/);
  if (token) headers['X-XSRF-TOKEN'] = decodeURIComponent(token[1]);
  if (json !== undefined) headers['Content-Type'] = 'application/json';

  const response = await fetch(path, { method, headers, signal, body: json === undefined ? form : JSON.stringify(json) });
  if (!response.ok) {
    if (response.status === 401) window.dispatchEvent(new Event('signed-out'));
    const problem = await response.json().catch(() => ({}));
    throw Object.assign(new Error(problem.detail || `The request failed (${response.status})`), { status: response.status });
  }
  return response;
}

/** Sends a request and returns the JSON answer, if there is one. */
export async function api(method, path, json) {
  const response = await request(method, path, { json });
  return response.status === 204 ? undefined : response.json();
}

/**
 * Shows a form in a dialog.
 * Fields are { name, label, type, options, required, hint, ... }, where type is an input type, 'textarea',
 * 'select' or 'checks' (several choices). Options are [value, label] pairs.
 * The dialog stays open with a message when save fails.
 */
export function showForm(title, fields, values, save) {
  const error = element('p', { className: 'error', role: 'alert' });
  const submit = element('button', { className: 'primary', textContent: 'Save' });
  const form = element('form', {},
    element('h2', { textContent: title }),
    ...fields.map(field => createField(field, values[field.name])),
    error,
    element('div', { className: 'buttons' },
      element('button', { type: 'button', textContent: 'Cancel', onclick: () => dialog.close() }), submit));
  const dialog = element('dialog', { onclose: () => dialog.remove() }, form);

  form.onsubmit = async event => {
    event.preventDefault();
    submit.disabled = true;
    error.textContent = '';
    try {
      await save(Object.fromEntries(fields.map(field => [field.name, readField(form, field)])));
      dialog.close();
    } catch (problem) {
      error.textContent = problem.message;
    } finally {
      submit.disabled = false;
    }
  };
  document.body.append(dialog);
  dialog.showModal();
}

function createField(field, value) {
  const { name, label, type = 'text', options = [], hint, ...properties } = field;
  if (type === 'checks') {
    return element('fieldset', {}, element('legend', { textContent: label }),
      ...options.map(([key, text]) => element('label', { className: 'check' },
        element('input', { type: 'checkbox', name, value: key, checked: value?.includes(key) }), text)),
      options.length ? '' : element('small', { textContent: 'None yet' }),
      hint && options.length ? element('small', { textContent: hint }) : '');
  }
  let input;
  if (type === 'select') {
    input = element('select', { name },
      ...options.map(([key, text]) => element('option', { value: key, textContent: text })));
    input.value = value ?? options[0]?.[0] ?? '';
  } else if (type === 'checkbox') {
    return element('label', { className: 'check' }, element('input', { type, name, checked: Boolean(value) }), label);
  } else {
    input = element(type === 'textarea' ? 'textarea' : 'input', { name, ...properties });
    if (type !== 'textarea') input.type = type;
    if (type === 'number') input.step = properties.step ?? '1';
    input.value = value ?? '';
  }
  return element('label', {}, label, input, hint ? element('small', { textContent: hint }) : '');
}

function readField(form, { name, type }) {
  if (type === 'checks') {
    return [...form.querySelectorAll(`input[name="${name}"]:checked`)].map(input => input.value);
  }
  const input = form.elements[name];
  if (type === 'checkbox') return input.checked;
  if (input.value === '') return null;
  return type === 'number' ? Number(input.value) : input.value;
}
