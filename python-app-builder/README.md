# Python App Builder

A modular Termux CLI and Kivy Android utility that copies a selected `.py` file into a generated Kivy project, wraps it with a menu/console runner, and exports a folder and ZIP. It can also dispatch a GitHub Actions workflow in a repository that already contains the generated project.

## Files

- `builder_core.py`: validation, project generation, ZIP export, history listing, and GitHub workflow dispatch.
- `cli_builder.py`: interactive Rich-free CLI, compatible with Termux Python.
- `app_builder.py`: Kivy mobile interface with a file chooser and settings controls.
- `main.py`: Buildozer entry point for the builder app.
- `buildozer.spec`: Builder app configuration.
- `.github/workflows/build-apk.yml`: Workflow to build this Builder App APK.

## Termux: CLI first

```sh
pkg update -y
pkg install -y python git
python -m pip install --upgrade pip
mkdir -p ~/python_app_builder
# Copy this project folder to ~/python_app_builder, then:
cd ~/python_app_builder
python cli_builder.py
```

Choose `[1]` and enter a script path, then `[2]` to adjust metadata, navigation, permissions, and dependencies. Choose `[3]` to generate both a project folder and ZIP under `outputs/`. The generator copies the chosen file as `user_app.py` and creates a Kivy `main.py`, `buildozer.spec`, `project_config.json`, and a workflow file.

### CLI checks

```sh
python -m py_compile builder_core.py cli_builder.py app_builder.py main.py
python - <<'PY'
from pathlib import Path
from builder_core import AppConfig, generate_project, export_zip
p = generate_project(Path('sample.py'), Path('outputs/sample'), AppConfig())
print(export_zip(p, Path('outputs/sample.zip')))
PY
```

Create `sample.py` before the test if needed, e.g. `printf 'print("hello from bundled script")\n' > sample.py`.

## Run the Kivy builder on a desktop

Use a Python environment with Kivy installed, then run `python main.py`. On Android, install the Builder App APK from the GitHub workflow artifact, select a script accessible to the app, configure it, then generate a project ZIP in app-private storage. Android scoped-storage rules may limit the file chooser to accessible locations; copy input scripts into a location exposed to the app if necessary.

## Build the Builder App APK with GitHub Actions

1. Create a GitHub repository and push all files in this folder to its `main` branch.
2. On GitHub, open **Actions → Build Python App Builder APK → Run workflow** (or push a change).
3. When complete, open the run and download the `python-app-builder-apk` artifact. It contains the debug APK.

The workflow uses Buildozer/python-for-android; the first build can take several minutes. For a signed release APK, configure keystore signing separately; the included workflow produces a debug APK only.

## Trigger a generated app build from the CLI

The generated project includes `.github/workflows/build-apk.yml`. Push that generated project to a repository first, enabling Actions. Then set a fine-grained GitHub token with Actions write permission and run the CLI's option `[4]`:

```sh
export GITHUB_TOKEN='YOUR_FINE_GRAINED_TOKEN'
python cli_builder.py
```

The token is read from the environment and is not saved by the tool. The current API integration dispatches an existing workflow; it does **not** upload files, commit changes, or download the eventual artifact. The build artifact is available on that repo's Actions run page. A public or suitably configured remote is required for the action to run.

## Permissions and dependencies

Permissions are opt-in. Request `INTERNET` only if the bundled script genuinely needs network access. `ACCESS_NETWORK_STATE` is similarly optional. Legacy external-storage permissions are listed for compatibility but are generally not the right approach on modern Android because of scoped storage; avoid enabling them unless you understand the platform requirements. Add only dependencies supported by python-for-android/Buildozer; desktop-only packages may fail to compile.

## Script safety and compatibility

The generated wrapper executes the selected Python file in-process when **Run** is pressed, on a background thread, and captures standard output/error into the console. It cannot forcibly terminate a stuck Python thread. Review scripts before running them: they run with the app's granted permissions. This is a general-purpose wrapper and does not add network endpoints or bypass functionality. The builder does not guarantee that arbitrary desktop Python code, native extensions, GUI libraries, or scripts relying on terminal input will work on Android. Console display captures ordinary Python stdout/stderr; Kivy UI updates from the user's script should be scheduled through Kivy's `Clock`.
