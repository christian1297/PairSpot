# Screenshots

The project page ([README](../../README.md)) shows these four images:

| File | Content |
|---|---|
| `main.png` | Main screen, top: status card, main switch, trigger devices |
| `settings.png` | Main screen, scrolled down: settings, battery threshold, notifications |
| `triggers.png` | "Edit" trigger devices: the selection list |
| `howto.png` | "How PairSpot works": the built-in explanation |

Tips:

- Portrait PNGs straight from the phone are fine; the page scales them to 240 px width. The
  current images are cut below the status bar and use invented device names and addresses.
- **Privacy:** the trigger device list shows Bluetooth addresses (MAC), and device names can be
  personal. Use neutral device names or blur them before committing.
- Taking a screenshot over USB, without touching the phone's screenshot folder:

  ```powershell
  adb exec-out screencap -p > docs\screenshots\main.png
  ```

  (In Windows PowerShell 5.1 use `cmd /c "adb exec-out screencap -p > docs\screenshots\main.png"`,
  because PowerShell's `>` would change the binary data.)
