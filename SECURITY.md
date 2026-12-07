# Security policy

## Reporting a vulnerability
Please **don't** open a public issue for security problems.

Email **tech@sudosys.org** with:
- what you found and where (file, screen or feature)
- steps to reproduce it
- the SudoOS version and your Android version

We'll reply within 3 working days and keep you updated until it's fixed. We're happy to credit you in the release notes if you'd like.

## Scope
SudoOS runs Ubuntu through proot. Linux users and file permissions inside Ubuntu are **not** a security boundary (see *Limitations* in the README), so issues that only rely on that are expected behaviour. Reports about the Android app itself, the VNC connection, downloads and backups are all in scope.
