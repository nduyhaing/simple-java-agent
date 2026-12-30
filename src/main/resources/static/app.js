import { startAdmin } from './admin.js';
import { startChat } from './chat.js';
import { api, request } from './common.js';

const find = id => document.getElementById(id);
const form = find('sign-in-form');
let setupNeeded = false;

async function start() {
  const session = await api('GET', '/api/session');
  setupNeeded = session.setupNeeded;
  find('sign-in').hidden = Boolean(session.account);
  find('app').hidden = !session.account;
  if (session.account) {
    find('account-name').textContent = session.account.name;
    find('open-admin').hidden = session.account.role !== 'ADMIN';
    await startChat();
    return;
  }
  find('sign-in-hint').textContent = setupNeeded ? 'Welcome. Create the administrator account to begin.' : '';
  form.querySelector('button').textContent = setupNeeded ? 'Create account' : 'Sign in';
  form.password.autocomplete = setupNeeded ? 'new-password' : 'current-password';
  form.name.focus();
}

form.onsubmit = async event => {
  event.preventDefault();
  const error = find('sign-in-error');
  error.textContent = '';
  const name = form.elements.name.value;
  const password = form.elements.password.value;
  try {
    if (setupNeeded) {
      await api('POST', '/api/setup', { name, password });
      setupNeeded = false;
    }
    await request('POST', '/api/login', { form: new URLSearchParams({ username: name.trim(), password }) });
  } catch (problem) {
    error.textContent = problem.status === 401 ? 'The name or password is wrong, or the account is turned off' : problem.message;
    return;
  }
  form.reset();
  await start();
};

find('sign-out').onclick = async () => {
  await request('POST', '/api/logout');
  location.reload(); // Clears everything the page still holds.
};

window.addEventListener('signed-out', () => {
  if (!find('app').hidden) location.reload();
});

find('open-admin').onclick = () => {
  find('chat').hidden = true;
  find('admin').hidden = false;
  startAdmin();
};

find('close-admin').onclick = () => {
  find('admin').hidden = true;
  find('chat').hidden = false;
  startChat();
};

start();
