# MCP SSE/Streamable-HTTP Auth Token Validation — Decision Needed

**Date:** 2026-02 (issue #46)

## Problem

`community-mcp-server`'s custom SSE and Streamable-HTTP transport controllers
parse the `Authorization` header but never validate the token:

- `community-mcp-server/src/main/java/adrianmikula/jakartamigration/mcp/McpSseController.java`
  (`// TODO: Validate token if needed`)
- `community-mcp-server/src/main/java/adrianmikula/jakartamigration/mcp/McpStreamableHttpController.java`
  (`// TODO: Validate token if needed`)

## Context

- The TypeSpec model in `spec/plugin-components.tsp` defines an optional
  `AuthenticationSettings` for the MCP server with `AuthenticationType`
  values: `NONE`, `API_KEY`, `BASIC`, `BEARER` — i.e. auth is a configurable
  option, and "no authentication" is a supported mode.
- These transports are intended for local/stdio-adjacent use; the stdio
  transport has no auth at all, so token validation on SSE alone would not
  change the overall security posture for local deployments.
- No spec or requirements doc currently mandates bearer-token validation for
  the community MCP server transports.

## Decision Required

A human should decide whether auth is required for these transports:

1. **If auth is required**: define the token source (config property? env var?
   per-deployment?), implement validation in both controllers, and add tests.
2. **If auth is not required for community**: remove the `Authorization`
   parsing/TODOs or document that the header is accepted-but-ignored for
   forward compatibility, and record the decision here.

Do NOT guess — this is a security-relevant behavioural decision.

## Related Note (no action)

`McpSseController` stores SSE connections in an in-memory map (self-described
as a "simple implementation"). This is acceptable for single-instance/local
deployments but will not survive restarts or scale horizontally. Revisit if
the SSE transport is ever exposed beyond localhost or run with multiple
replicas.
