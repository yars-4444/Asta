from __future__ import annotations

import json
import os
import re
import shutil
import zipfile
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Iterable


@dataclass
class AppConfig:
    app_name: str = "My Python App"
    package_name: str = "org.example.myapp"
    version: str = "1.0.0"
    orientation: str = "portrait"
    theme: str = "dark"
    menu_sections: list[str] = field(default_factory=lambda: ["Home", "Runner", "Console", "Config", "Files", "About"])
    android_permissions: list[str] = field(default_factory=list)
    requirements: list[str] = field(default_factory=lambda: ["python3", "kivy"])
    source_filename: str = "user_app.py"

    def validate(self) -> None:
        if not self.app_name.strip() or len(self.app_name) > 50:
            raise ValueError("App name must contain 1–50 characters.")
        if not re.fullmatch(r"[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+", self.package_name):
            raise ValueError("Package name must look like org.example.myapp.")
        if not re.fullmatch(r"\d+\.\d+\.\d+", self.version):
            raise ValueError("Version must use MAJOR.MINOR.PATCH, for example 1.0.0.")
        if self.orientation not in {"portrait", "landscape", "all"}:
            raise ValueError("Orientation must be portrait, landscape, or all.")
        valid_permissions = {"INTERNET", "ACCESS_NETWORK_STATE", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE"}
        invalid = set(self.android_permissions) - valid_permissions
        if invalid:
            raise ValueError(f"Unsupported permission(s): {', '.join(sorted(invalid))}")
        allowed_sections = {"Home", "Runner", "Console", "Config", "Files", "About"}
        if not self.menu_sections or set(self.menu_sections) - allowed_sections:
            raise ValueError("Choose one or more supported menu sections.")
        for requirement in self.requirements:
            if not re.fullmatch(r"[A-Za-z0-9_.-]+(\s*[<>=!~]+\s*[A-Za-z0-9_.+*-]+)?", requirement):
                raise ValueError(f"Invalid Buildozer requirement: {requirement}")

    @classmethod
    def from_dict(cls, data: dict) -> "AppConfig":
        known = cls.__dataclass_fields__.keys()
        config = cls(**{k: v for k, v in data.items() if k in known})
        config.validate()
        return config


def load_python_file(path: str | Path) -> Path:
    source = Path(path).expanduser().resolve()
    if not source.is_file() or source.suffix.lower() != ".py":
        raise ValueError("Select an existing .py file.")
    if source.stat().st_size > 10 * 1024 * 1024:
        raise ValueError("The selected script exceeds the 10 MB limit.")
    return source


def _safe_name(value: str) -> str:
    return re.sub(r"[^a-zA-Z0-9]+", "_", value).strip("_").lower() or "generated_app"


def _runner_template(config: AppConfig) -> str:
    sections = json.dumps(config.menu_sections)
    app_name = json.dumps(config.app_name)
    theme = json.dumps(config.theme)
    return '''# Generated Kivy wrapper. The bundled user_app.py executes only when Run is pressed.
import contextlib, io, os, queue, runpy, sys, threading, traceback
from pathlib import Path
from kivy.app import App
from kivy.clock import Clock
from kivy.lang import Builder
from kivy.properties import StringProperty
from kivy.uix.boxlayout import BoxLayout
from kivy.uix.label import Label
from kivy.uix.button import Button
from kivy.uix.textinput import TextInput

APP_TITLE = __APP_TITLE__
MENU_SECTIONS = __SECTIONS__
THEME = __THEME__

KV = r"""
<Root>:
    orientation: 'vertical'
    padding: dp(10)
    spacing: dp(8)
    BoxLayout:
        size_hint_y: None
        height: dp(48)
        Label:
            text: app.title
            bold: True
            font_size: '20sp'
        Button:
            text: 'Run'
            size_hint_x: None
            width: dp(80)
            on_release: root.run_script()
        Button:
            text: 'Stop view'
            size_hint_x: None
            width: dp(100)
            on_release: root.append_log('Stop cannot forcibly terminate a Python thread; restart the app to stop a stuck script.')
    ScrollView:
        do_scroll_x: False
        GridLayout:
            id: menu
            cols: 1
            size_hint_y: None
            height: self.minimum_height
            spacing: dp(4)
    Label:
        text: 'Console / Logs'
        size_hint_y: None
        height: dp(24)
        halign: 'left'
        text_size: self.size
    TextInput:
        id: output
        readonly: True
        multiline: True
        size_hint_y: .55
        background_color: (.07,.08,.10,1) if app.theme == 'dark' else (.95,.95,.95,1)
        foreground_color: (.92,.94,.98,1) if app.theme == 'dark' else (.1,.1,.1,1)
"""

class Root(BoxLayout):
    def __init__(self, **kwargs):
        super().__init__(**kwargs)
        self.events = queue.Queue()
        self.worker = None
        Clock.schedule_interval(self.drain, .15)
        Clock.schedule_once(self.make_menu, 0)

    def make_menu(self, *_):
        for section in MENU_SECTIONS:
            b = Button(text=section, size_hint_y=None, height='38dp')
            b.bind(on_release=lambda _btn, name=section: self.select_section(name))
            self.ids.menu.add_widget(b)

    def select_section(self, name):
        messages = {
            'Home': 'Choose Run to execute the bundled script. Script output appears below.',
            'Runner': 'The bundled user_app.py runs in a background thread.',
            'Console': 'Console output is captured while the script runs.',
            'Config': 'Edit app options in project_config.json before rebuilding.',
            'Files': 'App-private files are stored in the application data directory.',
            'About': 'Generated by Python App Builder. Review the bundled script before running.'}
        self.append_log(f'[{name}] {messages.get(name, name)}')

    def append_log(self, text):
        self.ids.output.text += str(text) + '\\n'

    def run_script(self):
        if self.worker and self.worker.is_alive():
            self.append_log('A script is already running.')
            return
        script = Path(__file__).with_name('user_app.py')
        if not script.exists():
            self.append_log('Bundled user_app.py is missing.')
            return
        self.append_log(f'Running {script.name}…')
        def work():
            capture = io.StringIO()
            try:
                sys.path.insert(0, str(script.parent))
                with contextlib.redirect_stdout(capture), contextlib.redirect_stderr(capture):
                    runpy.run_path(str(script), run_name='__main__')
            except BaseException:
                capture.write(traceback.format_exc())
            finally:
                self.events.put(capture.getvalue() or '[Script finished with no console output]')
        self.worker = threading.Thread(target=work, daemon=True)
        self.worker.start()

    def drain(self, *_):
        while not self.events.empty():
            self.append_log(self.events.get_nowait())

class GeneratedApp(App):
    title = APP_TITLE
    theme = THEME
    def build(self):
        Builder.load_string(KV)
        return Root()

if __name__ == '__main__':
    GeneratedApp().run()
'''.replace("__APP_TITLE__", app_name).replace("__SECTIONS__", sections).replace("__THEME__", theme)


def _buildozer_spec(config: AppConfig) -> str:
    permissions = ", ".join(config.android_permissions)
    requirements = ",".join(dict.fromkeys(config.requirements + ["python3", "kivy"]))
    return f'''[app]

title = {config.app_name}
package.name = {_safe_name(config.package_name.rsplit('.', 1)[-1])}
package.domain = {config.package_name.rsplit('.', 1)[0]}
source.dir = .
source.include_exts = py,json,txt,png,jpg,kv
version = {config.version}
requirements = {requirements}
orientation = {config.orientation}
fullscreen = 0

# Android permissions are opt-in in the builder configuration.
android.permissions = {permissions}
android.api = 35
android.minapi = 23
android.ndk = 25b
android.archs = arm64-v8a, armeabi-v7a
p4a.branch = v2024.01.21

[buildozer]
log_level = 2
warn_on_root = 1
'''


def _workflow() -> str:
    return '''name: Build Android APK
on:
  workflow_dispatch:
  push:
    branches: [ main, master ]
    paths:
      - "*.py"
      - "buildozer.spec"
      - ".github/workflows/build-apk.yml"
permissions:
  contents: read
  actions: read
jobs:
  build:
    runs-on: ubuntu-22.04
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-python@v5
        with:
          python-version: "3.11"
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: "17"
      - uses: android-actions/setup-android@v4
        with:
          packages: "platform-tools platforms;android-35 build-tools;35.0.0"
      - name: Install system dependencies
        run: |
          sudo apt-get update
          sudo apt-get install -y git zip unzip autoconf libtool pkg-config \\
            zlib1g-dev libncurses5-dev libncursesw5-dev libtinfo6 cmake libffi-dev libssl-dev
      - name: Configure Buildozer to use the installed SDK
        run: |
          SDK_ROOT="${ANDROID_HOME:-$ANDROID_SDK_ROOT}"
          if [ -z "$SDK_ROOT" ]; then echo "Android SDK path is not set"; exit 1; fi
          mkdir -p "$SDK_ROOT/tools/bin"
          ln -sf "$(command -v sdkmanager)" "$SDK_ROOT/tools/bin/sdkmanager"
          export SDK_ROOT
          python - <<'PY'
          import os
          from pathlib import Path
          spec = Path("buildozer.spec")
          text = spec.read_text()
          settings = f"android.sdk_path = {os.environ['SDK_ROOT']}\\nandroid.skip_update = True\\nandroid.accept_sdk_license = True\\n"
          spec.write_text(text.replace("[app]\\n", "[app]\\n" + settings, 1))
          PY
      - name: Install Buildozer
        run: python -m pip install --upgrade buildozer Cython==0.29.36
      - name: Build debug APK
        run: buildozer -v android debug
      - name: Upload APK artifact
        uses: actions/upload-artifact@v4
        with:
          name: android-apk
          path: bin/*.apk
          if-no-files-found: error
          retention-days: 14
'''


def generate_project(source: str | Path, output_dir: str | Path, config: AppConfig) -> Path:
    config.validate()
    source_path = load_python_file(source)
    out = Path(output_dir).expanduser().resolve()
    out.mkdir(parents=True, exist_ok=True)
    shutil.copy2(source_path, out / "user_app.py")
    (out / "main.py").write_text(_runner_template(config), encoding="utf-8")
    (out / "buildozer.spec").write_text(_buildozer_spec(config), encoding="utf-8")
    workflow_dir = out / ".github" / "workflows"
    workflow_dir.mkdir(parents=True, exist_ok=True)
    (workflow_dir / "build-apk.yml").write_text(_workflow(), encoding="utf-8")
    (out / "project_config.json").write_text(json.dumps(asdict(config), indent=2), encoding="utf-8")
    (out / "README.md").write_text(
        f"# {config.app_name}\n\nGenerated Kivy wrapper for `{source_path.name}`. Review `user_app.py` before running it.\n\n"
        "Build locally with `buildozer -v android debug`, or push this folder to GitHub and run the `Build Android APK` workflow.\n\n"
        "Python scripts execute with the app's permissions. Only bundle code you trust; Android API access and desktop-only libraries may not work.\n",
        encoding="utf-8")
    return out


def export_zip(project_dir: str | Path, zip_path: str | Path) -> Path:
    source = Path(project_dir).expanduser().resolve()
    if not source.is_dir():
        raise ValueError("Generate the project folder before exporting it.")
    destination = Path(zip_path).expanduser().resolve()
    destination.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(destination, "w", zipfile.ZIP_DEFLATED) as archive:
        for item in source.rglob("*"):
            if item.is_file():
                archive.write(item, item.relative_to(source.parent))
    return destination


def dispatch_github_workflow(owner: str, repo: str, workflow: str, ref: str = "main", token: str | None = None) -> str:
    """Dispatch a workflow in a repository that already contains the generated project.

    This does not upload files or create commits; use git push first. Token is read from
    GITHUB_TOKEN if omitted and is never persisted by this module.
    """
    import requests
    token = token or os.environ.get("GITHUB_TOKEN")
    if not token:
        raise ValueError("Set GITHUB_TOKEN in the environment (fine-grained token with Actions: write).")
    if not re.fullmatch(r"[A-Za-z0-9_.-]+", owner) or not re.fullmatch(r"[A-Za-z0-9_.-]+", repo):
        raise ValueError("Invalid GitHub owner/repository.")
    if not re.fullmatch(r"[A-Za-z0-9_.-]+\.ya?ml", workflow):
        raise ValueError("Workflow must be a workflow filename, e.g. build-apk.yml.")
    url = f"https://api.github.com/repos/{owner}/{repo}/actions/workflows/{workflow}/dispatches"
    response = requests.post(url, headers={"Authorization": f"Bearer {token}", "Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28"}, json={"ref": ref}, timeout=30)
    if response.status_code != 204:
        raise RuntimeError(f"GitHub workflow dispatch failed ({response.status_code}): {response.text[:500]}")
    return f"Workflow dispatched for {owner}/{repo} on ref {ref}. Check the repository Actions tab for the APK artifact."


def list_projects(history_dir: str | Path) -> list[Path]:
    path = Path(history_dir).expanduser()
    return sorted((p for p in path.iterdir() if p.is_dir()), key=lambda p: p.stat().st_mtime, reverse=True) if path.exists() else []


def save_config(config: AppConfig, path: str | Path) -> None:
    config.validate()
    Path(path).write_text(json.dumps(asdict(config), indent=2), encoding="utf-8")


def load_config(path: str | Path) -> AppConfig:
    return AppConfig.from_dict(json.loads(Path(path).read_text(encoding="utf-8")))
