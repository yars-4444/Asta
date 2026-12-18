#!/usr/bin/env python3
from __future__ import annotations

import os
import shutil
from pathlib import Path

from builder_core import AppConfig, dispatch_github_workflow, export_zip, generate_project, list_projects

BASE = Path.home() / "python_app_builder"
OUTPUTS = BASE / "outputs"
CONFIG = AppConfig()
SOURCE: Path | None = None
LAST_PROJECT: Path | None = None


def ask(prompt: str, default: str = "") -> str:
    suffix = f" [{default}]" if default else ""
    value = input(f"{prompt}{suffix}: ").strip()
    return value or default


def choose_script() -> None:
    global SOURCE
    value = ask("Path to .py file")
    path = Path(value).expanduser()
    if path.is_dir():
        candidates = sorted(path.glob("*.py"))
        if not candidates:
            print("No .py files found in that folder.")
            return
        for i, item in enumerate(candidates, 1):
            print(f"{i}. {item.name}")
        try:
            path = candidates[int(ask("File number")) - 1]
        except (ValueError, IndexError):
            print("Invalid selection.")
            return
    try:
        from builder_core import load_python_file
        SOURCE = load_python_file(path)
        print(f"Selected: {SOURCE}")
    except Exception as exc:
        print(f"Cannot select file: {exc}")


def configure() -> None:
    global CONFIG
    print("\nConfigure app metadata (press Enter to keep the current value).")
    CONFIG.app_name = ask("App name", CONFIG.app_name)
    CONFIG.package_name = ask("Package name", CONFIG.package_name)
    CONFIG.version = ask("Version", CONFIG.version)
    CONFIG.orientation = ask("Orientation (portrait/landscape/all)", CONFIG.orientation).lower()
    CONFIG.theme = ask("Theme (dark/light)", CONFIG.theme).lower()
    print("Sections: Home, Runner, Console, Config, Files, About")
    sections = ask("Comma-separated menu sections", ",".join(CONFIG.menu_sections))
    CONFIG.menu_sections = [x.strip() for x in sections.split(",") if x.strip()]
    print("Optional permissions: INTERNET, ACCESS_NETWORK_STATE, READ_EXTERNAL_STORAGE, WRITE_EXTERNAL_STORAGE")
    permissions = ask("Comma-separated permissions (blank for none)", ",".join(CONFIG.android_permissions))
    CONFIG.android_permissions = [x.strip() for x in permissions.split(",") if x.strip()]
    requirements = ask("Comma-separated Python requirements", ",".join(CONFIG.requirements))
    CONFIG.requirements = [x.strip() for x in requirements.split(",") if x.strip()]
    try:
        CONFIG.validate()
        print("Configuration saved in memory.")
    except ValueError as exc:
        print(f"Invalid configuration: {exc}")


def generate() -> None:
    global LAST_PROJECT
    if SOURCE is None:
        print("Select a .py file first.")
        return
    name = ask("Output folder name", CONFIG.app_name.lower().replace(" ", "_"))
    target = OUTPUTS / name
    if target.exists() and ask("Folder exists. Replace it? (y/N)", "N").lower() != "y":
        print("Cancelled.")
        return
    if target.exists():
        shutil.rmtree(target)
    try:
        LAST_PROJECT = generate_project(SOURCE, target, CONFIG)
        print(f"Project created: {LAST_PROJECT}")
        if ask("Also export ZIP? (Y/n)", "Y").lower() != "n":
            zip_path = export_zip(LAST_PROJECT, OUTPUTS / f"{name}.zip")
            print(f"ZIP created: {zip_path}")
    except Exception as exc:
        print(f"Project generation failed: {exc}")


def trigger_build() -> None:
    print("This dispatches an existing workflow; first commit and push the generated project to GitHub.")
    owner = ask("GitHub owner")
    repo = ask("Repository")
    workflow = ask("Workflow filename", "build-apk.yml")
    ref = ask("Branch/ref", "main")
    try:
        print(dispatch_github_workflow(owner, repo, workflow, ref))
    except Exception as exc:
        print(f"Build dispatch failed: {exc}")


def history() -> None:
    projects = list_projects(OUTPUTS)
    if not projects:
        print("No generated projects found.")
    else:
        print("Generated project folders:")
        for item in projects:
            print(f" - {item} ({item.stat().st_mtime:%Y-%m-%d %H:%M})")
    zips = sorted(OUTPUTS.glob("*.zip"), key=lambda p: p.stat().st_mtime, reverse=True) if OUTPUTS.exists() else []
    if zips:
        print("ZIP exports:")
        for item in zips:
            print(f" - {item}")


def main() -> None:
    OUTPUTS.mkdir(parents=True, exist_ok=True)
    while True:
        print("\n=== Python App Builder ===")
        print("[1] Select / Upload .py File")
        print("[2] Configure App & Menu Options")
        print("[3] Generate App Project / Export")
        print("[4] Build .apk (GitHub Actions Integration)")
        print("[5] Manage Templates & Output History")
        print("[0] Exit")
        choice = input("> ").strip()
        if choice == "1": choose_script()
        elif choice == "2": configure()
        elif choice == "3": generate()
        elif choice == "4": trigger_build()
        elif choice == "5": history()
        elif choice == "0": break
        else: print("Choose one of the listed options.")


if __name__ == "__main__":
    try:
        main()
    except (KeyboardInterrupt, EOFError):
        print("\nExiting.")
