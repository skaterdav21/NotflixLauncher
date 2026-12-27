#!/usr/bin/env bash
# Fails when anything but the Notflix skin differs from the stable launcher release it is built on.
# To move to a newer stable launcher: merge its tag, then update BASE to that tag's commit.
set -euo pipefail
BASE=60a46e14af042152ec8f2bf84260d7d6aff022a5 # Br0ck25/NuvioTVLauncher 1.2.5
git cat-file -e "$BASE^{commit}" 2>/dev/null || git fetch -q --depth=1 origin "$BASE"
J='app/src/main/java/com/nuvio/tv'
ALLOWED="^(\.github/|scripts/(notflix_brand_|check_skin_only)|SKIN\.md$|README\.md$\
|app/src/[^/]+/res/|app/src/main/assets/navidrome-setup\.html$|app/build\.gradle\.kts$|app/launcher\.gradle$\
|$J/MainActivity\.kt$|$J/core/launcher/LauncherSetupPage\.kt$|$J/data/local/LayoutPreferenceDataStore\.kt$\
|$J/domain/model/ThemeAccess\.kt$|$J/livetv/branding/LiveTvBranding\.kt$|$J/ui/components/BrandGradientBackground\.kt$\
|$J/ui/screens/account/AuthQrSignInScreen\.kt$|$J/music/MusicComponents\.kt$|$J/ui/screens/profile/ProfileSelectionViewModel\.kt$|$J/ui/screens/settings/(Layout|Theme)SettingsViewModel\.kt$\
|$J/ui/theme/(Theme|ThemeColors)\.kt$|app/src/test/java/com/nuvio/tv/domain/model/ThemeAccessTest\.kt$)"
extra=$(git diff --name-only "$BASE" HEAD | grep -vE "$ALLOWED" || true)
# Fixes taken on top of the stable release (SKIN.md lists them). Keep this short.
FIXES="$J/core/launcher/LauncherHost.kt $J/core/launcher/LauncherAccessibilityService.kt $J/ui/screens/setup/LauncherHostCompose.kt"
for f in $FIXES; do extra=$(printf '%s\n' "$extra" | grep -vxF "$f" || true); done
if [ -n "$extra" ]; then echo "Not part of the skin, but changed from the stable launcher:"; echo "$extra"; exit 1; fi
echo "Only the skin differs from the stable launcher."
