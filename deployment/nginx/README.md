# Gateway interruption page

`unavailable.html` is a self-contained NextAI Commerce fallback. Its logo and styles work without the application. It follows the saved `nextai_theme` cookie when present, otherwise the system theme. Retry follows a link (GET); it never replays a form submission.

## Nginx-only installation

The owner authorized this configuration-only hotfix December 7, 2026. The app JAR, version, database, integration policy and scheduled backups are unchanged. Install the exact reviewed page at `/var/www/nextai-gateway/unavailable.html` (root-owned644, parent755) and `unavailable.conf` at `/etc/nginx/snippets/nextai-unavailable.conf`. Merge one include into the existing HTTPS server block; preserve all existing proxy, TLS and HTTP redirect directives.

The snippet retains502/503/504 status, uses an internal exact location, declares HTML/UTF-8 explicitly and sends `Cache-Control: no-store`. It deliberately does not enable `proxy_intercept_errors`; application/API error bodies continue unchanged. The internal URI is not a public asset endpoint. Preserve inherited security headers; inspect the active configuration before merging because Nginx header inheritance is contextual.

The guarded installation validates exact prior configuration and application identities, serializes against app deployments with the existing release lock, retains a small protected config preimage for narrow rollback, and runs `nginx -t` before a graceful Nginx reload. No application restart or simulated production outage is needed. An ephemeral Nginx process bound only to private Unix sockets can check the exact installed snippet's generated502/503/504 status/body/HTML/no-store contract and unchanged upstream503JSON response. It must exit and remove its own fixture files before completion. This is HTTP configuration health, not browser/UI testing.

On validation/reload failure restore only the owned site change and previously absent installed files after exact-byte guards; revalidate the original configuration before any recovery reload. Never overwrite an external concurrent edit, alter certificates, change interception, replace API responses, or return200 for an outage. Record actual outcome separately from the application release number.
