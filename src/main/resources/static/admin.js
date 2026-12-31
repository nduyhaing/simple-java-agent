import { columnChart } from './chart.js';
import { api, element, request, showAvatar, showForm } from './common.js';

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

let agentFilter = ''; // Stays while the page is open.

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
    { name: 'topP', label: 'Top P (0 to 1)', type: 'number', min: 0, max: 1, step: '0.05', hint: "Lower keeps to likelier words. Change this or the temperature, not both. Empty for the model's default." },
    { name: 'maxTokens', label: 'Longest answer in tokens', type: 'number', min: 1, hint: "Empty for the model's default." },
    { name: 'tools', label: 'Tools', type: 'checks', options: Object.entries(tools).map(([name, text]) => [name, `${name}: ${text}`]) },
    { name: 'mcpServers', label: 'MCP servers', type: 'checks', hint: 'With all their tools, until you choose some under MCP tools.', options: servers.map(server => [server.id, server.name]) },
  ];
  const chosen = (agent, serverId) => agent.mcpServers.find(choice => choice.serverId === serverId);
  const edit = agent => showForm(agent.id ? 'Change agent' : 'Add agent', fields,
    { ...agent, mcpServers: agent.mcpServers.map(choice => choice.serverId) },
    values => save('/api/admin/agents', agent.id, {
      ...values, description: values.description ?? '',
      mcpServers: values.mcpServers.map(serverId => chosen(agent, serverId) ?? { serverId, tools: null }),
    }, showAgents));
  const describe = (agent, server) => {
    const only = chosen(agent, server.id).tools;
    return only ? `${server.name} (${only.length} chosen)` : server.name;
  };

  const list = table(['Name', 'Model', 'Tools', 'Status', ''], agents.map(agent => [
      element('div', { className: 'agent-name' }, showAvatar(agent), agent.name),
      agent.model ?? 'Default',
      [...agent.tools, ...servers.filter(server => chosen(agent, server.id)).map(server => describe(agent, server))].join(', '),
      agent.active ? 'Active' : 'Off',
      [button('Change', () => edit(agent)), button('Documents', () => showDocuments(agent)),
        button('Picture', () => chooseAvatar(agent)),
        ...(agent.avatar ? [button('Remove picture', async () => {
          await api('DELETE', `/api/admin/agents/${agent.id}/avatar`);
          await showAgents();
        })] : []),
        ...(agent.mcpServers.length ? [button('MCP tools', () => chooseMcpTools(agent, servers))] : []),
        removeButton(agent.name, `/api/admin/agents/${agent.id}`, showAgents)],
    ]));
  const none = element('p', { textContent: 'No agent has this in its name.' });
  const search = element('input', { type: 'search', value: agentFilter, placeholder: 'Search by name', ariaLabel: 'Search by name' });
  const filter = () => {
    agentFilter = search.value;
    const wanted = agentFilter.trim().toLowerCase();
    const rows = [...list.querySelectorAll('tbody tr')];
    rows.forEach((row, index) => { row.hidden = !agents[index].name.toLowerCase().includes(wanted); });
    none.hidden = rows.some(row => !row.hidden);
  };
  search.oninput = filter;
  filter();
  page('Agents', 'Add agent', () => edit({ active: true, tools: [], mcpServers: [] }), element('div', {}, search, list, none));
}

const AVATAR_SIDE = 128;

/** Asks for a picture and sends the middle of it, made small. */
function chooseAvatar(agent) {
  const picker = element('input', { type: 'file', accept: 'image/png,image/jpeg,image/webp,image/gif' });
  picker.onchange = () => attempt(async () => {
    const bitmap = await createImageBitmap(picker.files[0]).catch(() => {
      throw new Error(`${picker.files[0].name} is not a picture that can be used.`);
    });
    const side = Math.min(bitmap.width, bitmap.height);
    const canvas = element('canvas', { width: AVATAR_SIDE, height: AVATAR_SIDE });
    const context = canvas.getContext('2d');
    context.imageSmoothingQuality = 'high';
    context.drawImage(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side, 0, 0, AVATAR_SIDE, AVATAR_SIDE);
    const form = new FormData();
    form.append('file', await new Promise(resolve => canvas.toBlob(resolve, 'image/png')), 'picture');
    await request('PUT', `/api/admin/agents/${agent.id}/avatar`, { form });
    await showAgents();
  });
  picker.click();
}

/** Lets an administrator limit an agent to some tools of its MCP servers. */
async function chooseMcpTools(agent, servers) {
  const choices = await Promise.all(agent.mcpServers.map(async ({ serverId, tools }) => {
    const { name } = servers.find(server => server.id === serverId);
    try {
      const offered = await api('GET', `/api/admin/mcp-servers/${serverId}/tools`);
      const gone = (tools ?? []).filter(tool => !offered.some(offer => offer.name === tool));
      return {
        serverId, tools, label: name,
        options: [...offered.map(tool => [tool.name, `${tool.name}: ${tool.description ?? ''}`]),
          ...gone.map(tool => [tool, `${tool} (no longer offered)`])],
      };
    } catch {
      return { serverId, tools, label: `${name} (cannot connect)`, options: (tools ?? []).map(tool => [tool, tool]) };
    }
  }));
  const fields = choices.flatMap(({ serverId, label, options }) => [
    { name: `all-${serverId}`, label: `All tools of ${label}, also future ones`, type: 'checkbox' },
    { name: `only-${serverId}`, label: 'Otherwise only these', type: 'checks', options },
  ]);
  const values = Object.fromEntries(choices.flatMap(({ serverId, tools }) =>
    [[`all-${serverId}`, !tools], [`only-${serverId}`, tools ?? []]]));
  showForm(`MCP tools of ${agent.name}`, fields, values, result => {
    const mcpServers = choices.map(({ serverId, label }) => {
      if (result[`all-${serverId}`]) return { serverId, tools: null };
      const tools = result[`only-${serverId}`];
      if (!tools.length) throw new Error(`Choose a tool of ${label}, or remove the server from the agent.`);
      return { serverId, tools };
    });
    return save('/api/admin/agents', agent.id, { ...agent, mcpServers }, showAgents);
  });
}

async function showDocuments(agent) {
  const path = `/api/admin/agents/${agent.id}/documents`;
  const list = element('div');
  const status = element('p');
  const found = element('div');
  let shown; // The list as last drawn, so that polling does not disturb anyone.

  const refresh = async () => {
    const documents = await api('GET', path);
    if (shown !== JSON.stringify(documents)) {
      shown = JSON.stringify(documents);
      list.replaceChildren(documents.length ? table(['Name', 'Status', 'Added', ''], documents.map(row))
        : element('p', { textContent: 'No documents yet. The agent can look things up in what you add here.' }));
    }
    if (documents.some(document => document.status === 'WAITING')) poll();
  };
  let timer;
  const poll = () => {
    clearTimeout(timer);
    timer = setTimeout(() => {
      if (list.isConnected) refresh().catch(poll); // Tries again when the app restarts, for example.
    }, 2000);
  };

  const row = document => {
    const own = `/api/admin/documents/${document.id}`;
    const readAgain = async () => {
      if (document.status === 'READY'
        && !confirm('Fetch this page again? Passages you changed by hand are replaced.')) return;
      await api('POST', `${own}/read`);
      await refresh();
    };
    const change = () => showForm('Change document', [
      { name: 'name', label: 'Name', required: true, maxLength: 200, hint: 'Agents name it in their answers.' },
      { name: 'active', label: 'The agent uses this document', type: 'checkbox' },
    ], document, async values => {
      await api('PUT', own, values);
      await refresh();
    });
    const waiting = document.status === 'WAITING';
    return [
      document.address
        ? element('a', { href: document.address, target: '_blank', rel: 'noopener noreferrer', textContent: document.name })
        : document.name,
      waiting ? 'Reading…' : document.status === 'FAILED'
        ? element('span', { className: 'error', textContent: `Failed: ${document.error}` })
        : document.active ? 'In use' : 'Off',
      new Date(document.createdAt).toLocaleString(),
      [button('Passages', () => showPassages(agent, document)), button('Change', change),
        ...(!waiting && (document.address || document.status === 'FAILED')
          ? [button(document.status === 'FAILED' ? 'Try again' : 'Read again', readAgain)] : []),
        removeButton(document.name, own, refresh)],
    ];
  };

  const picker = element('input', { type: 'file', multiple: true, hidden: true, accept: '.pdf,.docx,.pptx,.xlsx,.html,.md,.txt,.csv' });
  picker.onchange = () => attempt(async () => {
    try {
      for (const file of picker.files) {
        status.textContent = `Sending ${file.name}…`;
        const form = new FormData();
        form.append('file', file);
        await request('POST', path, { form });
      }
    } finally {
      status.textContent = '';
      picker.value = ''; // Lets the same file be picked again.
      await refresh();
    }
  });
  const addPage = () => showForm('Add web page', [
    { name: 'address', label: 'Address', type: 'url', required: true, maxLength: 2000, hint: 'Public pages only, and only this one page.' },
  ], {}, async values => {
    await api('POST', `${path}/web-pages`, values);
    await refresh();
  });
  const addText = () => showForm('Add text', [
    { name: 'name', label: 'Name', required: true, maxLength: 200 },
    { name: 'text', label: 'Text', type: 'textarea', rows: 12, required: true, maxLength: 1000000 },
  ], {}, async values => {
    await api('POST', `${path}/texts`, values);
    await refresh();
  });

  const search = element('form', { className: 'search' },
    element('input', { name: 'question', required: true, maxLength: 1000, placeholder: 'A question', ariaLabel: 'A question' }),
    element('button', { textContent: 'Search' }));
  search.onsubmit = event => {
    event.preventDefault();
    attempt(async () => {
      found.replaceChildren(element('p', { textContent: 'Searching…' }));
      try {
        const question = new URLSearchParams({ question: search.elements.question.value });
        const passages = await api('GET', `/api/admin/agents/${agent.id}/passages?${question}`);
        found.replaceChildren(...passages.map(passage => element('article', { className: 'passage' },
          element('small', { textContent: `${passage.document}, ${Math.round(passage.similarity * 100)}% similar` }),
          element('p', { textContent: passage.text }))));
        if (!passages.length) found.append(element('p', { textContent: 'Nothing fits this question.' }));
      } catch (error) {
        found.replaceChildren();
        throw error;
      }
    });
  };

  await refresh();
  page(`Documents of ${agent.name}`, 'Add files', () => picker.click(), element('div', {}, picker,
    button('Add web page', addPage), ' ', button('Add text', addText), status, list,
    element('h3', { textContent: 'Try a search' }),
    element('p', { textContent: 'See which passages the agent gets for a question.' }), search, found,
    button('Back to agents', showAgents)));
}

async function showPassages(agent, document) {
  const path = `/api/admin/documents/${document.id}/passages`;
  const refresh = () => showPassages(agent, document);
  const passages = await api('GET', path);
  const edit = passage => showForm(passage.id ? 'Change passage' : 'Add passage', [
    { name: 'text', label: 'Text', type: 'textarea', rows: 14, required: true, maxLength: 6000 },
  ], passage, async values => {
    await (passage.id ? api('PUT', `/api/admin/passages/${passage.id}`, values) : api('POST', path, values));
    await refresh();
  });
  page(`Passages of ${document.name}`, 'Add passage', () => edit({}), element('div', {},
    ...passages.map((passage, index) => element('article', { className: 'passage' },
      element('p', { textContent: passage.text }),
      button('Change', () => edit(passage)), ' ',
      removeButton(`Passage ${index + 1}`, `/api/admin/passages/${passage.id}`, refresh))),
    passages.length ? '' : element('p', { textContent: 'No passages. The agent finds nothing in this document.' }),
    button('Back to documents', () => showDocuments(agent))));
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
    { name: 'transport', label: 'Connection', type: 'select', options: [['STREAMABLE_HTTP', 'Streamable HTTP'], ['SSE', 'SSE (older servers)']] },
    { name: 'url', label: 'Address', type: 'url', required: true, hint: 'For example https://example.com/mcp, or https://example.com/sse for SSE' },
    {
      name: 'token', label: 'Access token or API key', type: 'password', autocomplete: 'off',
      hint: server.hasToken ? 'Empty keeps the current token, unless you change the address.' : 'Optional.',
    },
    { name: 'header', label: 'Header for the token', maxLength: 100, hint: 'For example X-API-Key. Empty sends a bearer token, which most servers expect.' },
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
    { name: 'email', label: 'Email', type: 'email', maxLength: 254, hint: 'Optional. Only administrators see it; the app sends no mail.' },
    {
      name: 'password', label: 'Password', type: 'password', minLength: 8, maxLength: 72, autocomplete: 'new-password',
      required: !account.id, hint: account.id ? 'Empty keeps the current password.' : 'At least 8 characters.',
    },
    { name: 'role', label: 'Role', type: 'select', options: [['USER', 'User'], ['ADMIN', 'Administrator']] },
    { name: 'dailyTokenLimit', label: 'Tokens per day', type: 'number', min: 1, hint: 'Empty for no limit. Starts again at midnight in the TIME_ZONE set in .env, or in UTC.' },
    { name: 'active', label: 'This person can sign in', type: 'checkbox' },
  ], account, values => save('/api/admin/accounts', account.id, values, showAccounts));

  page('Accounts', 'Add account', () => edit({ active: true }), element('div', {},
    element('p', { textContent: 'Changing an account signs the person out.' }),
    table(['Name', 'Email', 'Role', 'Tokens per day', 'Status', ''], accounts.map(account => [
      account.name, account.email ?? '', account.role === 'ADMIN' ? 'Administrator' : 'User',
      account.dailyTokenLimit?.toLocaleString() ?? 'No limit', account.active ? 'Active' : 'Off',
      [button('Change', () => edit(account)),
        removeButton(account.name, `/api/admin/accounts/${account.id}`, showAccounts)],
    ]))));
}

let usageRange = { preset: '30' }; // Stays chosen while the page is open.

async function showUsage() {
  const presets = [['7', 'Last 7 days'], ['30', 'Last 30 days'], ['90', 'Last 90 days'], ['month', 'This month'],
    ['last-month', 'Last month'], ['own', 'Own range']];
  const preset = element('select', { ariaLabel: 'Period' },
    ...presets.map(([value, textContent]) => element('option', { value, textContent })));
  preset.value = usageRange.preset;
  const from = element('input', { type: 'date', ariaLabel: 'First day' });
  const to = element('input', { type: 'date', ariaLabel: 'Last day' });
  const own = element('span', { className: 'range' }, from, ' to ', to);
  const report = element('div');
  let latest = 0;

  const refresh = async () => {
    if (preset.value !== 'own') [from.value, to.value] = presetDays(preset.value);
    usageRange = { preset: preset.value, from: from.value, to: to.value };
    own.hidden = preset.value !== 'own';
    if (!from.value || !to.value) return; // Someone is still typing a date.
    const number = ++latest;
    report.classList.add('loading');
    try {
      const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
      const usage = await api('GET', `/api/admin/usage?${new URLSearchParams({ from: from.value, to: to.value, zone })}`);
      if (number === latest) report.replaceChildren(...usageReport(usage));
    } finally {
      if (number === latest) report.classList.remove('loading');
    }
  };
  if (usageRange.preset === 'own') [from.value, to.value] = [usageRange.from, usageRange.to];
  preset.onchange = from.onchange = to.onchange = () => attempt(refresh);

  content.replaceChildren(element('div', { className: 'heading' }, element('h2', { textContent: 'Tokens used' })),
    element('div', { className: 'filters' }, preset, own), report);
  await refresh();
}

/** First and last day as the date fields want them, in local time. */
function presetDays(preset) {
  const text = date => [date.getFullYear(), date.getMonth() + 1, date.getDate()]
    .map(part => String(part).padStart(2, '0')).join('-');
  const now = new Date();
  const day = (months, date) => text(new Date(now.getFullYear(), now.getMonth() + months, date));
  if (preset === 'month') return [day(0, 1), text(now)];
  if (preset === 'last-month') return [day(-1, 1), day(0, 0)];
  return [day(0, now.getDate() - Number(preset) + 1), text(now)];
}

function usageReport(usage) {
  const number = value => value.toLocaleString();
  const sum = (days, name) => days.reduce((total, day) => total + day[name], 0);
  const read = sum(usage.days, 'promptTokens');
  const written = sum(usage.days, 'completionTokens');
  const tile = (label, value) => element('div', { className: 'tile' },
    element('small', { textContent: label }), element('strong', { textContent: number(value) }));
  const tiles = element('div', { className: 'tiles' }, tile('Tokens', read + written), tile('Tokens read', read),
    tile('Tokens written', written), tile('Answers', sum(usage.days, 'replies')));
  if (!read && !written) return [tiles, element('p', { textContent: 'Nothing was used in this period.' })];

  const date = (day, options) => new Date(`${day}T00:00`).toLocaleDateString(undefined, options);
  const short = { day: 'numeric', month: 'short' };
  const long = { ...short, year: 'numeric' };
  // Columns of single days get too thin after about three months.
  const weekly = usage.days.length > 92;
  const groups = weekly
    ? Array.from({ length: Math.ceil(usage.days.length / 7) }, (_, week) => usage.days.slice(week * 7, week * 7 + 7))
    : usage.days.map(day => [day]);
  const columns = groups.map(days => ({
    label: date(days[0].day, short),
    title: days.length > 1 ? `${date(days[0].day, long)} to ${date(days.at(-1).day, long)}` : date(days[0].day, { weekday: 'short', ...long }),
    values: [sum(days, 'promptTokens'), sum(days, 'completionTokens')],
  }));
  const chart = columnChart(`Tokens per ${weekly ? 'week' : 'day'}`,
    [{ name: 'Tokens read', color: 'series-1' }, { name: 'Tokens written', color: 'series-2' }], columns);

  const totals = (title, rows) => [element('h3', { textContent: title }),
    table(['Name', 'Answers', 'Tokens read', 'Tokens written'], rows.map(row =>
      [row.name, ...[row.replies, row.promptTokens, row.completionTokens].map(number)]))];
  return [tiles, element('h3', { textContent: weekly ? 'By week' : 'By day' }), chart,
    element('details', {}, element('summary', { textContent: 'Show days as a table' }),
      table(['Day', 'Answers', 'Tokens read', 'Tokens written'], usage.days.map(day =>
        [date(day.day, long), ...[day.replies, day.promptTokens, day.completionTokens].map(number)]))),
    ...totals('By agent', usage.agents), ...totals('By person', usage.accounts), ...totals('By model', usage.models),
    element('p', { className: 'activity', textContent: 'Tokens include titles and summaries of chats, which do not count as answers.' })];
}
