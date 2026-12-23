# TCL G10 remote-key helper

This optional accessibility service is a non-filtering fallback for the TCL C6KS / Smart TV Pro
G10 Google TV 12 firmware documented in [tcl-g10-app-keys.md](tcl-g10-app-keys.md).

The firmware routes Netflix (4062), YouTube (4065), Prime Video (4099), TCL Channel (4020)
and the gear (83 / KEYCODE_NOTIFICATION) through launcherx. Disabling launcherx removes that
route. The helper reads only WindowManager's debug key-down lines and starts the matching app.
It does not request `flagRequestFilterKeyEvents`, so it never consumes or delays ordinary
Android key dispatch and does not interfere with held-volume repeat.

## Explicit opt-in

This is not enabled automatically. On the TV, after installing a build that contains the service,
the owner must grant log access and enable the service. Over the already-paired ADB connection:

```sh
pm grant com.gathin.tvhome android.permission.READ_LOGS
appops set com.gathin.tvhome APP_AUTO_START allow
appops set com.gathin.tvhome SYSTEM_ALERT_WINDOW allow
appops write-settings
svc=com.gathin.tvhome/com.gathin.tvhome.TclRemoteKeyService
s=$(settings get secure enabled_accessibility_services)
case ":$s:" in *":$svc:"*) ;; *) settings put secure enabled_accessibility_services "${s:+$s:}$svc" ;; esac
settings put secure accessibility_enabled 1
```

The service is deliberately restricted at runtime to TCL devices whose device is `G10` or
whose product begins `G10_4K`. On other devices it disables itself. It must not be enabled
as a blanket workaround for other TCL families.

## Current mapping

| Remote button | WindowManager keyCode | Action |
|---|---:|---|
| Gear | 83 / KEYCODE_NOTIFICATION | Android TV Settings |
| Netflix | 4062 | Netflix |
| YouTube | 4065 | YouTube |
| Prime Video | 4099 | Prime Video |
| TCL Channel | 4020 | Installed app labelled TCL Channel |

Unknown keys and all key-up / repeat events are ignored. The TCL Channel package is resolved
from the installed app label rather than assuming a package name.

## Limits and validation

The key codes and log format were observed on one TCL C6KS / G10 unit running Google TV 12,
build STT2.230203.001. This is a first device adapter, not proof that every TCL firmware logs
keys in the same format. Other TCL families must get their own evidence-based adapter or keep
their existing key path. If WindowManager stops logging these lines after a firmware update,
the service cannot restore those buttons until the adapter is updated.

Test on the real remote: gear, Netflix, YouTube, Prime Video, TCL Channel, and a long-held
Volume Up/Down press. Also verify the service is listed under `dumpsys accessibility` after
reboot and that the stock launcher is not needed for the mapped keys.
