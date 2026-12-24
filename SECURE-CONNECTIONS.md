# Secure connections for Mr. Dz VNC

## Important limitation

The current app speaks classic RFB/VNC over TCP. Classic VNC authentication is not transport encryption: it does **not** encrypt framebuffer updates, keyboard input, mouse input, or clipboard data. Do not connect directly over public Wi-Fi or the public internet. The app does not contain a stealth mode and does not hide network activity.

## Recommended: SSH local port forwarding

Use this when the VNC server is on another machine that you administer. The SSH connection encrypts the complete forwarded TCP stream in transit. Keep the VNC server bound to `127.0.0.1` on the remote machine so it is reachable only through SSH.

1. Install an SSH client on the Android device (for example, OpenSSH in Termux).
2. Verify the remote server's SSH host-key fingerprint through a trusted channel before accepting it. Do not disable host-key checking.
3. Start the tunnel from the Android device:

   ```sh
   ssh -N -T \
     -o ExitOnForwardFailure=yes \
     -o ServerAliveInterval=30 \
     -o ServerAliveCountMax=3 \
     -L 127.0.0.1:5901:127.0.0.1:5901 \
     your_user@your_server
   ```

   Replace `your_user@your_server` and the port `5901` with your own SSH account, host, and VNC port. Keep this SSH process running while using the viewer.

4. In Mr. Dz VNC, connect to host `127.0.0.1` and port `5901`. The app connects to the local end of the tunnel; SSH encrypts traffic between the Android device and the remote SSH server.
5. Disconnect the VNC session and stop the SSH tunnel when finished.

Use SSH keys protected by a passphrase where possible. Restrict the SSH account and firewall to the minimum access required. Do not expose the VNC port itself to the internet.

## NetHunter on the same Android device

If both Mr. Dz VNC and NetHunter/KeX run on the same Android device and can reach the same loopback interface, connect to `127.0.0.1:<VNC port>`. Keep the VNC server listening on loopback only. Loopback traffic does not traverse Wi-Fi or the mobile network, but it is not a substitute for device security; other local processes with sufficient access may still interact with local services.

If Android's app/container network isolation prevents the viewer from reaching NetHunter's loopback service, use a deliberately configured local bridge or SSH tunnel. Do not solve this by binding the VNC server to `0.0.0.0` or exposing it to an untrusted network.

## Security checklist

- [ ] VNC server is bound to loopback or otherwise firewall-restricted.
- [ ] Remote access uses SSH port forwarding or a trusted VPN.
- [ ] SSH host key was independently verified.
- [ ] SSH uses key authentication where practical; password login is strong and rate-limited if enabled.
- [ ] VNC port is not publicly exposed.
- [ ] Disconnect the session and tunnel when not in use.
- [ ] Do not share screenshots/logs containing hostnames, IP addresses, credentials, or keys.

## What this does not provide

This guide does not add TLS/VeNCrypt to the app. The app's RFB stream remains unencrypted if you connect directly to a VNC server. Encryption is provided by the separately managed SSH tunnel or VPN. SSH protects data in transit, but does not make the endpoint devices or a compromised server safe.
