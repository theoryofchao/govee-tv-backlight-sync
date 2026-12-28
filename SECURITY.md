# Security policy

Report vulnerabilities against the latest `main` branch. There are no maintained older release branches.

Use [Report a vulnerability](https://github.com/theoryofchao/govee-tv-backlight-sync/security/advisories/new)
to contact the maintainer privately. If that option is unavailable, open an issue asking
for a private reporting channel. Keep vulnerability details out of public issues, discussions and pull requests.

Include the affected commit, Android version, relevant settings, impact and a minimal way
to reproduce the problem on your own equipment. Replace personal data with examples.
Never attach private keys, pairing codes, full logs, account details or screen recordings of personal content.

## Testing safely

- Use a test device and a strip you control. The app selects the first matching H2A41 it hears.
- Keep the recording indicator visible. The optional icon setting grants broad debugging
  access and changes the indicator for every app on the device.
- Review changes to the build script and tests before running code from a fork. Keep signing
  keys and paired devices out of untrusted test environments.
- Build from reviewed source. The generated debug key is for local testing only.
