# Settings

Preferences, packaged applications, disabled-application recovery and host information.

Open **已停用应用**, select an application and click **重新启用**. The list is read
from SystemServer, and enable requests run off the UI thread. Failed requests keep
the entry available for retry. Refresh reloads the disabled list; previous/next
buttons navigate longer lists. The desktop automatically picks up restored entries
on its next background check (normally within three seconds).

Build: `bash packages/apps/build.sh settings`

Graphical regression: `bash packages/apps/settings/tests/run-tests.sh`
This uses Xvfb, native X11 clicks and a controlled AMS protocol server to verify
selection, rejection/retry, successful enable, empty state and Launcher automatic
updates. Screenshots are written to `out/settings-tests/`.
