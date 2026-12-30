-- The server in the mcp-server folder. Agents get its tools when an administrator picks it for them.
INSERT INTO mcp_server (id, name, url) VALUES (gen_random_uuid(), 'Web tools', '${mcp-server-url}')
ON CONFLICT DO NOTHING;
