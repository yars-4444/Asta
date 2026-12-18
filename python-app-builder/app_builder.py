from __future__ import annotations

import os
import shutil
from pathlib import Path

from kivy.app import App
from kivy.clock import Clock
from kivy.uix.boxlayout import BoxLayout
from kivy.uix.button import Button
from kivy.uix.checkbox import CheckBox
from kivy.uix.filechooser import FileChooserListView
from kivy.uix.label import Label
from kivy.uix.popup import Popup
from kivy.uix.scrollview import ScrollView
from kivy.uix.spinner import Spinner
from kivy.uix.textinput import TextInput

from builder_core import AppConfig, export_zip, generate_project, list_projects


class BuilderUI(BoxLayout):
    def __init__(self, **kwargs):
        super().__init__(orientation="vertical", padding=10, spacing=6, **kwargs)
        self.app = App.get_running_app()
        self.source: Path | None = None
        self.outputs = Path(self.app.user_data_dir) / "outputs"
        self.outputs.mkdir(parents=True, exist_ok=True)
        scroll = ScrollView()
        content = BoxLayout(orientation="vertical", size_hint_y=None, spacing=7, padding=4)
        content.bind(minimum_height=content.setter("height"))
        scroll.add_widget(content)
        self.add_widget(scroll)

        content.add_widget(Label(text="Python App Builder", size_hint_y=None, height=38, font_size="22sp"))
        self.file_label = Label(text="No .py file selected", size_hint_y=None, height=40, halign="left")
        content.add_widget(self.file_label)
        row = BoxLayout(size_hint_y=None, height=46, spacing=6)
        row.add_widget(self.button("Browse .py file", self.pick_file))
        self.path_input = TextInput(hint_text="Or enter full script path", multiline=False)
        row.add_widget(self.path_input)
        content.add_widget(row)

        self.name = self.field(content, "App name", "My Python App")
        self.package = self.field(content, "Package name", "org.example.myapp")
        self.version = self.field(content, "Version", "1.0.0")
        row2 = BoxLayout(size_hint_y=None, height=46, spacing=6)
        self.orientation = Spinner(text="portrait", values=("portrait", "landscape", "all"))
        self.theme = Spinner(text="dark", values=("dark", "light"))
        row2.add_widget(self.orientation)
        row2.add_widget(self.theme)
        content.add_widget(row2)

        content.add_widget(Label(text="Built-in sections", size_hint_y=None, height=28))
        self.section_checks = {}
        row3 = BoxLayout(size_hint_y=None, height=80, spacing=3)
        for item in ("Home", "Runner", "Console", "Config", "Files", "About"):
            col = BoxLayout(orientation="vertical")
            col.add_widget(Label(text=item, font_size="12sp"))
            check = CheckBox(active=True)
            self.section_checks[item] = check
            col.add_widget(check)
            row3.add_widget(col)
        content.add_widget(row3)

        content.add_widget(Label(text="Optional Android permissions", size_hint_y=None, height=28))
        self.permission_checks = {}
        row4 = BoxLayout(size_hint_y=None, height=120, spacing=3)
        for item in ("INTERNET", "ACCESS_NETWORK_STATE", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE"):
            col = BoxLayout(orientation="vertical")
            col.add_widget(Label(text=item.replace("_", " "), font_size="10sp"))
            check = CheckBox(active=False)
            self.permission_checks[item] = check
            col.add_widget(check)
            row4.add_widget(col)
        content.add_widget(row4)
        self.requirements = self.field(content, "Requirements (comma separated)", "python3,kivy")
        actions = BoxLayout(size_hint_y=None, height=48, spacing=6)
        actions.add_widget(self.button("Generate Project + ZIP", self.generate))
        actions.add_widget(self.button("Output History", self.show_history))
        content.add_widget(actions)
        self.status = Label(text="Generated projects are saved in this app's private storage.", size_hint_y=None, height=64)
        content.add_widget(self.status)

    @staticmethod
    def button(text, callback):
        b = Button(text=text)
        b.bind(on_release=callback)
        return b

    @staticmethod
    def field(parent, label, default):
        box = BoxLayout(orientation="vertical", size_hint_y=None, height=70)
        box.add_widget(Label(text=label, size_hint_y=.45, halign="left"))
        entry = TextInput(text=default, multiline=False, size_hint_y=.55)
        box.add_widget(entry)
        parent.add_widget(box)
        return entry

    def pick_file(self, *_):
        start = str(Path.home())
        chooser = FileChooserListView(path=start, filters=["*.py"], dirselect=False)
        layout = BoxLayout(orientation="vertical", spacing=5)
        layout.add_widget(chooser)
        buttons = BoxLayout(size_hint_y=None, height=45)
        popup = Popup(title="Choose a Python script", content=layout, size_hint=(.95, .9))
        def select(*_):
            if chooser.selection:
                self.set_source(chooser.selection[0])
                popup.dismiss()
        buttons.add_widget(Button(text="Select", on_release=select))
        buttons.add_widget(Button(text="Cancel", on_release=popup.dismiss))
        layout.add_widget(buttons)
        popup.open()

    def set_source(self, path):
        try:
            source = Path(path).expanduser().resolve()
            if not source.is_file() or source.suffix.lower() != ".py":
                raise ValueError("Please choose an existing .py file.")
            if source.stat().st_size > 10 * 1024 * 1024:
                raise ValueError("Maximum script size is 10 MB.")
            self.source = source
            self.file_label.text = str(source)
            self.path_input.text = str(source)
        except Exception as exc:
            self.notify(str(exc))

    def config(self):
        path = self.path_input.text.strip()
        if path:
            self.set_source(path)
        if self.source is None:
            raise ValueError("Select a Python script first.")
        requirements = [x.strip() for x in self.requirements.text.split(",") if x.strip()]
        config = AppConfig(
            app_name=self.name.text.strip(), package_name=self.package.text.strip(), version=self.version.text.strip(),
            orientation=self.orientation.text, theme=self.theme.text,
            menu_sections=[name for name, box in self.section_checks.items() if box.active],
            android_permissions=[name for name, box in self.permission_checks.items() if box.active],
            requirements=requirements,
        )
        config.validate()
        return config

    def generate(self, *_):
        try:
            config = self.config()
            folder = "app_" + "_".join(config.app_name.lower().split())
            destination = self.outputs / folder
            if destination.exists():
                shutil.rmtree(destination)
            project = generate_project(self.source, destination, config)
            zip_path = export_zip(project, self.outputs / f"{folder}.zip")
            self.status.text = f"Project: {project}\nZIP: {zip_path}"
            self.notify("Project and ZIP generated.")
        except Exception as exc:
            self.notify(str(exc))

    def show_history(self, *_):
        projects = list_projects(self.outputs)
        text = "\n".join(str(p) for p in projects) or "No project folders yet."
        self.notify(text, title="Output history")

    def notify(self, message, title="Builder"):
        Popup(title=title, content=Label(text=message), size_hint=(.9, .5)).open()


class AppBuilder(App):
    title = "Python App Builder"
    def build(self):
        return BuilderUI()


if __name__ == "__main__":
    AppBuilder().run()
