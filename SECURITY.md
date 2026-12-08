# Security policy

PairSpot runs a small service with shell (ADB) rights on the phone. Security reports are therefore
taken seriously.

## Reporting a vulnerability

Please **do not open a public issue**. Use GitHub's private vulnerability reporting instead:
*Security* tab of this repository → *Report a vulnerability*.

Please include the PairSpot version, the Android version and the steps to reproduce.

## Scope

Of particular interest:

- ways for another app to use the service or to switch the hotspot;
- ways to get code executed with shell rights through PairSpot;
- the start scripts loading anything other than the installed, verified APK;
- the optional Starter: using or extracting its ADB key without the user's fingerprint or PIN,
  making it start anything other than the installed PairSpot of the same signing key, connecting it
  to anything other than the phone's own debugging service, or getting the pairing code from it;
- the status query of PairSpot's provider answering anyone but the Starter.

Out of scope: attacks that already require an authorised ADB connection or root access - those
have full control over the phone without PairSpot. The design and the threat model are described in
[SPEC.md](SPEC.md), section 3.

## Supported versions

Only the latest release receives fixes.
