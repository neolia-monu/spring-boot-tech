# Security Policy

## Supported Versions

| Version | Supported |
| ------- | --------- |
| `0.1.x` | Yes (active development) |
| `1.0.x` | Planned |

## Reporting a Vulnerability

Please **do not** open a public GitHub issue for security vulnerabilities.

Instead, use GitHub's **Private Vulnerability Reporting** (Security tab -> Report a vulnerability) or contact the repository owner privately with:

1. A clear description of the vulnerability and potential impact.
2. Steps to reproduce (minimal PoC if available).
3. Affected module(s) and version/commit.

We aim to acknowledge reports within **72 hours** and provide a remediation plan within **7 business days**.

## Local Development Security Notes

- The local `docker-compose.yml` uses **dev-only** credentials (e.g., Vault dev root token, OpenLDAP seed passwords, Postgres local passwords) strictly for local learning and testing.
- **Never** reuse local development secrets in staging or production environments.
- Never commit real API keys, private keys, JWT signing secrets, or `.env` files to git.
