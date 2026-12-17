# Licensing Requirements

This document summarises the licensing requirements for the Jakarta Migration
codebase. It is a pointer to the authoritative sources — when in doubt, follow
those documents.

## Authoritative Sources

- `LICENSE` files — Each module carries its own license: `community-*` modules
  use Apache 2.0, `premium-*` modules use the proprietary license (root
  [`LICENSE`](../../LICENSE) is the proprietary text)
- [`NOTICE`](../../NOTICE) — Third-party attributions
- [`docs/community/licensing/`](../community/licensing/) — Open-core licensing
  plan, freemium setup, and licensing gap analysis
- [`docs/community/architecture/DEPENDENCY_BOUNDARIES.md`](../community/architecture/DEPENDENCY_BOUNDARIES.md)
  — Module dependency boundaries
- [`INDEX.md`](../../INDEX.md#license-structure) — Community vs premium module split
- `AGENTS.md` § Licensing — Rules for AI agents contributing code

## Requirements Summary

1. **Open-core split**
   - `community-*` modules are Apache 2.0 licensed.
   - `premium-*` modules are proprietary (see `LICENSE`).

2. **No upward references**
   - Community modules/classes must never reference premium modules/classes.
   - Premium modules may depend on community modules, never the reverse.

3. **Feature flags**
   - All premium features must be gated behind a premium feature flag.
   - Community features have no feature flag (always enabled).

4. **UI defaults**
   - New UI features go into `premium-intellij` and `premium-core` modules by
     default, unless specified otherwise.

5. **Monetization**
   - Premium features are sold via JetBrains Marketplace subscription
     ($49/month or $399/year). See
     [`docs/community/licensing/FREEMIUM_SETUP.md`](../community/licensing/FREEMIUM_SETUP.md).

## Verification

- Check module placement before adding new code (`AGENTS.md` pre-task steps).
- Verify no `community-*` → `premium-*` imports were introduced.
- Confirm premium features are behind the correct feature flag.
