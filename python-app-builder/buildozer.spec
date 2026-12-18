[app]

title = Python App Builder
package.name = pythonappbuilder
package.domain = org.example
source.dir = .
source.include_exts = py,kv,json,txt
version = 1.0.0
requirements = python3,kivy,requests
orientation = portrait
fullscreen = 0
android.permissions =
android.api = 35
android.minapi = 23
android.ndk = 25b
android.archs = arm64-v8a, armeabi-v7a
p4a.branch = v2024.01.21

[buildozer]
log_level = 2
warn_on_root = 1
