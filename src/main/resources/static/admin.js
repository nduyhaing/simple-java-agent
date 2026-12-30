import { api, element, request, showForm } from './common.js';

const content = document.getElementById('admin-content');
const tabs = { Agents: showAgents, Models: showProviders, MCP: showMcpServers, Accounts: showAccounts, Usage: showUsage };

export function startAdmin() {
  select('Agents');
}

function select(name) {
  document.getElementById('admin-tabs').replaceChildren(...Object.keys(tabs).map(tab =>
    element('button', { textContent: tab, role: 'tab', ariaSelected: String(tab === name), onclick: () => select(tab) })));
  content.replaceChildren();
  attempt(tabs[name]);
}

/** Runs an action and shows its error, if any, at the top. */
async function attempt(action) {
  content.querySelector(':scope > .error')?.remove();
  try {
    await action();
  } catch (error) {
    content.prepend(element('p', { className: 'error', role: 'alert', textContent: error.message }));
  }
}

function button(textContent, action) {
  return element('button', { textContent, onclick: () => attempt(action) });
}

function removeButton(name, path, refresh) {
  return button('Delete', async () => {
    if (!confirm(`Delete "${name}"?`)) return;
    await api('DELETE', path);
    await refresh();
  });
}

/** Rows are lists of texts and elements. */
function table(headings, rows) {
  return element('div', { className: 'table' }, element('table', {},
    element('thead', {}, element('tr', {}, ...headings.map(textContent => element('th', { textContent })))),
    element('tbody', {}, ...rows.map(cells => element('tr', {}, ...cells.map(cell => element('td', {}, ...[cell].flat())))))));
}

function page(title, addLabel, add, body) {
  content.replaceChildren(
    element('div', { className: 'heading' }, element('h2', { textContent: title }), button(addLabel, add)), body);
}

/** Creates an entry, or changes it when it has an id. */
async function save(path, id, values, refresh) {
  await api(id ? 'PUT' : 'POST', id ? `${path}/${id}` : path, values);
  await refresh();
}

async function showAgents() {
  const [agents, tools, providers, servers] = await Promise.all(
    ['agents', 'tools', 'providers', 'mcp-servers'].map(name => api('GET', `/api/admin/${name}`)));
  const fields = [
    { name: 'name', label: 'Name', required: true, maxLength: 100 },
    { name: 'description', label: 'Description', maxLength: 500 },
    { name: 'instructions', label: 'Instructions', type: 'textarea', rows: 6, required: true, maxLength: 20000 },
    { name: 'active', label: 'People can chat with this agent', type: 'checkbox' },
    { name: 'providerId', label: 'Provider', type: 'select', options: [['', 'Default'], ...providers.map(p => [p.id, p.name])] },
    { name: 'model', label: 'Model', maxLength: 200, hint: 'For Azure OpenAI, the deployment name. Empty for the default model.' },
    { name: 'temperature', label: 'Temperature (0 to 2)', type: 'number', min: 0, max: 2, step: '0.1', hint: "Empty for the model's default." },
    { name: 'maxTokens', label: 'Longest answer in tokens', type: 'number', min: 1, hint: "Empty for the model's default." },
    { name: 'tools', label: 'Tools', type: 'checks', options: Object.entries(tools).map(([name, text]) => [name, `${name}: ${text}`]) },
    { name: 'mcpServers', label: 'MCP servers', type: 'checks', options: servers.map(server => [server.id, server.name]) },
  ];
  const edit = agent => showForm(agent.id ? 'Change agent' : 'Add agent', fields, agent,
    values => save('/api/admin/agents', agent.id, { ...values, description: values.description ?? '' }, showAgents));

  page('Agents', 'Add agent', () => edit({ active: true, tools: [], mcpServers: [] }),
    table(['Name', 'Model', 'Tools', 'Status', ''], agents.map(agent => [
      agent.name,
      agent.model ?? 'Default',
      [...agent.tools, ...servers.filter(server => agent.mcpServers.includes(server.id)).map(server => server.name)].join(', '),
      agent.active ? 'Active' : 'Off',
      [button('Change', () => edit(agent)), button('Documents', () => showDocuments(agent)),
        removeButton(agent.name, `/api/admin/agents/${agent.id}`, showAgents)],
    ])));
}

async function showDocuments(agent) {
  const path = `/api/admin/agents/${agent.id}/documents`;
  const refresh = () => showDocuments(agent);
  const documents = await api('GET', path);
  const picker = element('input', { type: 'file', multiple: true, hidden: true, accept: '.pdf,.docx,.pptx,.xlsx,.html,.md,.txt,.csv' });
  const status = element('p');
  picker.onchange = () => attempt(async () => {
    try {
      for (const file of picker.files) {
        status.textContent = `Reading ${file.name}…`;
        const form = new FormData();
        form.append('file', file);
        await request('POST', path, { form });
      }
    } finally {
      await refresh();
    }
  });
  page(`Documents of ${agent.name}`, 'Add files', () => picker.click(), element('div', {}, picker, status,
    documents.length
      ? table(['Name', 'Added', ''], documents.map(document => [
        document.name, new Date(document.createdAt).toLocaleString(),
        [removeButton(document.name, `/api/admin/documents/${document.id}`, refresh)],
      ]))
      : element('p', { textContent: 'No documents yet. The agent can look things up in the files you add here.' }),
    button('Back to agents', showAgents)));
}

async function showProviders() {
  const kinds = [['OPENAI', 'OpenAI or compatible'], ['AZURE_OPENAI', 'Azure OpenAI'], ['OLLAMA', 'Ollama']];
  const providers = await api('GET', '/api/admin/providers');
  const edit = provider => showForm(provider.id ? 'Change provider' : 'Add provider', [
    { name: 'name', label: 'Name', required: true, maxLength: 100 },
    { name: 'kind', label: 'Kind', type: 'select', options: kinds },
    { name: 'baseUrl', label: 'Address', type: 'url', required: true, hint: 'For example https://api.openai.com/v1' },
    {
      name: 'apiKey', label: 'API key', type: 'password', autocomplete: 'off',
      hint: provider.hasApiKey ? 'Empty keeps the current key, unless you change the address.' : 'Ollama needs none.',
    },
  ], provider, values => save('/api/admin/providers', provider.id, values, showProviders));

  page('Model providers', 'Add provider', () => edit({}), element('div', {},
    element('p', { textContent: 'Agents use the default provider from the .env file unless you choose one of these.' }),
    table(['Name', 'Kind', 'Address', ''], providers.map(provider => [
      provider.name, kinds.find(([kind]) => kind === provider.kind)[1], provider.baseUrl,
      [button('Change', () => edit(provider)),
        removeButton(provider.name, `/api/admin/providers/${provider.id}`, showProviders)],
    ]))));
}

async function showMcpServers() {
  const servers = await api('GET', '/api/admin/mcp-servers');
  const result = element('div');
  const edit = server => showForm(server.id ? 'Change MCP server' : 'Add MCP server', [
    { name: 'name', label: 'Name', required: true, maxLength: 100 },
    { name: 'url', label: 'Address (Streamable HTTP)', type: 'url', required: true, hint: 'For example https://example.com/mcp' },
    {
      name: 'token', label: 'Access token', type: 'password', autocomplete: 'off',
      hint: server.hasToken ? 'Empty keeps the current token, unless you change the address.' : 'Optional. Sent as a bearer token.',
    },
  ], server, values => save('/api/admin/mcp-servers', server.id, values, showMcpServers));
  const test = async server => {
    result.replaceChildren(element('p', { textContent: `Connecting to ${server.name}…` }));
    try {
      const tools = await api('GET', `/api/admin/mcp-servers/${server.id}/tools`);
      result.replaceChildren(element('h3', { textContent: `Tools of ${server.name}` }),
        table(['Name', 'Description'], tools.map(tool => [tool.name, tool.description ?? ''])));
    } catch (error) {
      result.replaceChildren();
      throw error;
    }
  };

  page('MCP servers', 'Add server', () => edit({}), element('div', {},
    element('p', { textContent: 'Connect only servers you trust: agents send them parts of the chat.' }),
    table(['Name', 'Address', ''], servers.map(server => [
      server.name, server.url,
      [button('Test', () => test(server)), button('Change', () => edit(server)),
        removeButton(server.name, `/api/admin/mcp-servers/${server.id}`, showMcpServers)],
    ])), result));
}

async function showAccounts() {
  const accounts = await api('GET', '/api/admin/accounts');
  const edit = account => showForm(account.id ? 'Change account' : 'Add account', [
    { name: 'name', label: 'Name', required: true, maxLength: 100 },
    {
      name: 'password', label: 'Password', type: 'password', minLength: 8, maxLength: 72, autocomplete: 'new-password',
      required: !account.id, hint: account.id ? 'Empty keeps the current password.' : 'At least 8 characters.',
    },
    { name: 'role', label: 'Role', type: 'select', options: [['USER', 'User'], ['ADMIN', 'Administrator']] },
    { name: 'dailyTokenLimit', label: 'Tokens per day', type: 'number', min: 1, hint: 'Empty for no limit.' },
  ], account, values => save('/api/admin/accounts', account.id, values, showAccounts));

  page('Accounts', 'Add account', () => edit({}), element('div', {},
    element('p', { textContent: 'Changing an account signs the person out.' }),
    table(['Name', 'Role', 'Tokens per day', ''], accounts.map(account => [
      account.name, account.role === 'ADMIN' ? 'Administrator' : 'User',
      account.dailyTokenLimit?.toLocaleString() ?? 'No limit',
      [button('Change', () => edit(account)),
        removeButton(account.name, `/api/admin/accounts/${account.id}`, showAccounts)],
    ]))));
}

async function showUsage() {
  const usage = await api('GET', '/api/admin/usage?days=30');
  const totals = (title, rows) => [element('h3', { textContent: title }),
    table(['Name', 'Answers', 'Tokens read', 'Tokens written'], rows.map(row =>
      [row.name, ...[row.replies, row.promptTokens, row.completionTokens].map(number => number.toLocaleString())]))];

  content.replaceChildren(element('h2', { textContent: 'Tokens used in the last 30 days' }),
    ...totals('By agent', usage.agents), ...totals('By person', usage.accounts), ...totals('By model', usage.models),
    element('h3', { textContent: 'By day' }),
    table(['Day', 'Tokens'], usage.days.map(({ day, tokens }) => [day, tokens.toLocaleString()])));
}
