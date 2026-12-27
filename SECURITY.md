# Security and privacy

OpenReader Remote is intended for a trusted private tailnet, not public hosting. Never enable Tailscale Funnel or router port forwarding for the bridge. Keep Tailscale and OpenReader updated. Only authorize phones you trust.

Sensitive files must remain out of Git: OAuth authorization, pairing keys, signed worker URLs, signing keystores/passwords, book libraries/text/audio, personal network addresses and diagnostic logs. Review all changes for accidental secrets before publishing. PC credentials are stored in the user's local application data directory; restrict access to that Windows account and do not copy them into the checkout. Phone pairing settings use Android Keystore encryption.

The bridge authenticates requests and binds only to localhost. It requests OpenReader scopes for reader control/read, documents read, audio generation, offline refresh, and document write for explicit per-book voice changes. It exposes no general-purpose document write or arbitrary proxy endpoint. Voice requests validate a current local Kokoro catalogue and reject stale edits. Phone playback may transfer the selected book's text and audio to the authorized device; use the project only for content you are allowed to access.

For a suspected leak, revoke the OpenReader connected app, rotate the bridge pairing key, disconnect compromised tailnet devices, and replace exposed signing keys if appropriate. Removing a secret from a later Git commit is not sufficient if it was previously committed.

The bridge manager accepts only a manifest signed by the pinned public release certificate. It authenticates the fixed GitHub channel, verifies the version, exact ZIP length and SHA-256, permits only the known bridge source files, and refuses downgrade, unowned processes and active phone sessions. The separately generated local manager secret is never returned to the phone. The paired phone can request only check or installation of an already verified release, not arbitrary paths, URLs or commands. The Windows EXE is currently unsigned; verify its release checksum before running it.

This is a public development preview. Report potential vulnerabilities privately to the maintainer; do not post secrets in public issues.