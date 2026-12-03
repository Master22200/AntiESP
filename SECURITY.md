# Security Policy

## Reporting a vulnerability

Please do not publish vulnerability details, exploit steps, proof-of-concept code, affected server information, or sensitive logs in public GitHub Issues, Discussions, comments, or community channels.

**Preferred channel:** use the repository's **Security** tab and select **Report a vulnerability** (GitHub private vulnerability reporting). The repository maintainer must enable this feature in GitHub settings before the private reporting form becomes available.

If the private reporting option is not available, open a minimal public issue titled **Security contact request** without technical details. Ask for a private reporting route. Do not include reproduction steps, packet captures, server addresses, credentials, player data, world saves, or exploit code in that issue.

Reports may be written in Russian or English. Please include, through the private channel:

- affected Minecraft version and AntiESP branch;
- affected AntiESP file version and, if known, source commit;
- NeoForge/Forge version and relevant optional integrations;
- impact and a concise description of the affected protection boundary;
- reproduction steps and sanitized logs, where safe to share.

Please test only on servers and environments you own or are explicitly authorized to assess.

## Branches covered

Security reports are accepted for all three source lines and their corresponding distributed files:

| Branch | Minecraft | Notes |
|---|---|---|
| `main` | 1.21.11 | Core-only development source line. A successful build is not a security certification. |
| `mc-1.21.1` | 1.21.1 | Separate source line with optional Create and Sable compatibility. Verify the exact distributed JAR against its source before attributing a report to a particular commit. |
| `mc-1.20.1` | 1.20.1 | Legacy/candidate line. Known open validation items are documented in `RELEASE-BLOCKERS-RU.md`; do not treat this line as security-certified. |

The presence of a file on a distribution platform, a passing CI workflow, or a successful single-player test does not imply that every network or gameplay security scenario has been tested.

## Response and coordinated disclosure

The maintainer will review reports and, where appropriate, coordinate a fix and disclosure. No fixed response or remediation SLA is promised. Please allow reasonable time for investigation before public disclosure.
