# Security and privacy

OpenReader Remote is intended for a trusted private tailnet, not public hosting. Never enable Tailscale Funnel or router port forwarding for the bridge. Keep Tailscale and OpenReader updated. Only authorize phones you trust.

Sensitive files must remain out of Git: OAuth authorization, pairing keys, signed worker URLs, signing keystores/passwords, book libraries/text/audio, personal network addresses and diagnostic logs. Review all changes for accidental secrets before publishing. PC credentials are stored in the user's local application data directory; restrict access to that Windows account and do not copy them into the checkout. Phone pairing settings use Android Keystore encryption.

The bridge authenticates requests and binds only to localhost. It requests OpenReader scopes for reader control/read, documents read, audio generation and offline refresh, not document editing. Phone playback may transfer the selected book's text and audio to the authorized device; use the project only for content you are allowed to access.

For a suspected leak, revoke the OpenReader connected app, rotate the bridge pairing key, disconnect compromised tailnet devices, and replace exposed signing keys if appropriate. Removing a secret from a later Git commit is not sufficient if it was previously committed.

This is a private development preview. Report potential vulnerabilities privately to the maintainer; do not post secrets in public issues.