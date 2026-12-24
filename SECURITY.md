# Security policy

Mr. Dz VNC is intended to connect to VNC servers that you own or are authorized to access.

- Do not expose classic VNC directly to the public internet.
- Classic VNC challenge-response authentication does not encrypt the framebuffer or input stream. Use a trusted LAN or SSH/VPN tunnel.
- The app does not store the VNC password in SharedPreferences.
- Report security issues privately to the repository maintainer rather than publishing credentials, host details, or exploit steps in an issue.

The current implementation does not provide TLS, VeNCrypt, or RealVNC-specific authentication. Do not treat it as a hardened remote-access client for untrusted networks.
