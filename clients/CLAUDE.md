# Clients

Guidance for the Healdan Helper, the LibreOffice extension and the Office add-ins. Their CI (`clients.yml`, the helper's releases) is in `.github/CLAUDE.md`. It was moved out of the root `CLAUDE.md`, so that it loads only when Claude works on files here. The root file still applies, and its "Where the rest lives" lists the other files like this one.

- **Healdan's clients** live under `clients/`: the Healdan Helper (`clients/helper/`, .NET 10), the LibreOffice extension (`clients/libreoffice/`, Python with UNO and the standard library only) and the Office add-in (`clients/office/`, JavaScript with no dependencies). The Developer Guide's Desktop Clients page (`site/content/developer/desktop-clients.md`) has how they work: the cycle, the local copies, the channel and its routes, the add-in and its port. M3's spec is `docs/superpowers/specs/2026-10-24-m3-office-integration-design.md`, M3.5's (Microsoft Office on the Mac) is `docs/superpowers/specs/2026-10-30-m3-5-microsoft-office-design.md`, and M3.6's (PDFs in CoffeePDF) is `docs/superpowers/specs/2026-11-01-m3-6-pdfs-in-coffeepdf-design.md`.
  - Each client has a `CLAUDE.md` of its own: `helper/CLAUDE.md`, `office/CLAUDE.md` (the Office and Outlook add-ins) and `libreoffice/CLAUDE.md`.
  - Put anything testable in `Healdan.Helper.Core`, which has no windows and which `Healdan.Helper.Core.Tests` drives, the extension's logic in `healdan_logic.py`, which the tests run without LibreOffice, and the Office add-in's in `clients/office/web/healdan.js`, which has no Office or page in it and which Node's test runner drives. The app's own code that needs Avalonia to test goes in `Healdan.Helper.Tests`, which runs Avalonia headless with Skia's drawing and the helper's own styles, so a test can make a window and click it (`SetUpOfficeWindowTests`).
- A form's custom properties follow its Class (`docs/superpowers/specs/2026-12-21-properties-by-class-design.md` §5.4): the rule is `FormModel`'s alone, in `Shown`, `CanSave`, `CanPatch`, `Values`, `Carry` and `Prefill`, so a window shows what `Shown` has and follows it on `Changed`, as `PropertiesForm` does. A yes-or-no limited to Classes (`FormField.IsYesNoList`) is a list, not a tick box, its Yes and No from `OptionsFor`. A server that sends no `classWhenBlank` leaves nothing out. A helper released before this shows every property, and the server refuses a value where it doesn't apply (C10).
- Helper tests with `[Trait("Category", "Stack")]` need `HEALDAN_STACK_URL` and skip without it; `StackProviderSignInTests` also needs `HEALDAN_STACK_SIGNIN_PROVIDER`. `docker/smoke-test.sh` step 5d runs them against the smoke stack, only with `SMOKE_HELPER_TEST=1` (CI sets it, after setting up .NET), and fails unless two passed and none skipped (`HELPER_STACK_TESTS` in the script, which a new `Stack` test changes). A pull request that changes only the helper, the extension or the icons doesn't build the image, so those tests run on master after the merge and on pull requests that change the server.

## Commands

Run from the repository root.

```bash
dotnet test clients/helper/Healdan.Helper.sln             # the desktop helper's tests (.NET 10 SDK; global.json pins it)
dotnet test clients/helper/Healdan.Helper.sln --filter "Category=MacKeychain" # the real macOS keychain, by hand on a Mac
HEALDAN_MAC_OFFICE=1 dotnet test clients/helper/Healdan.Helper.sln --filter "Category=MacOffice" # the real Word, Excel and PowerPoint, by hand on a Mac with Office (they open windows)
python3 -m unittest discover -s clients/libreoffice/tests -v # the LibreOffice extension's tests (standard library only)
node --test 'clients/office/test/*.test.js'               # the Office add-in's logic (Node 22+, nothing to install; Node 21+ takes the argument as a file pattern, so a folder fails)
clients/libreoffice/build.sh                              # the LibreOffice extension, packaged as clients/libreoffice/healdan.oxt (reproducible)
dotnet run --project clients/helper/tools/IconRender      # the extension's toolbar images and icon, from the helper's icons (by hand, on a Mac)
clients/helper/packaging/mac/package.sh 1.2.3             # Healdan Helper.app and its .dmg, on a Mac; signed only with SIGN_IDENTITY set
clients/helper/packaging/linux/package.sh 1.2.3 amd64     # the Ubuntu 26.04 .deb (or arm64) in packaging/linux/out/; needs no signing
HEALDAN_HELPER_DEV_ROOT=/tmp/hh dotnet run --project clients/helper/Healdan.Helper # a Debug helper with its files and keychain entry apart; no links or .oxt, and no notifications on a Mac (on Linux they go through notify-send)
```
