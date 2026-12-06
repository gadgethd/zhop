# Security

Zhop is a LAN-only app. It is designed to talk to printers on a trusted local network and does not phone home.

## Reporting a vulnerability

Please do not open a public issue for a security problem. Email the maintainer or use GitHub's private vulnerability reporting for this repository.

Include:
- affected version/commit,
- steps to reproduce,
- impact,
- any suggested fix.

## Scope

Relevant: credential storage, private-network guard bypass, command injection through printer names/macros, unsafe defaults that could cause a printer to move or heat unexpectedly.

Out of scope: vulnerabilities in Klipper, Moonraker, Bambu Lab firmware, or Bambuddy itself. Report those upstream.
