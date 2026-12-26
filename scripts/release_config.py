"""The version of a release, which several files must agree on.

  python3 scripts/release_config.py                  check it and print it for the workflows
  python3 scripts/release_config.py set 2.0.0 9      change it everywhere

A version with "-", such as 2.0.0-beta.1, is a prerelease. The second number is
Android's version code, which has to grow with every build that reaches a phone.
"""
import json
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parent.parent
VERSION = r"\d+\.\d+\.\d+(?:-[a-zA-Z0-9.-]+)?"


def read_properties(path):
    values = {}
    for line in path.read_text(encoding="utf8").splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        key, value = line.split("=", 1)
        if key in values:
            raise ValueError("Duplicate release setting: " + key)
        values[key] = value
    return values


def read_json(path):
    return json.loads(path.read_text(encoding="utf8"))


def write_json(path, value):
    with path.open("w", encoding="utf8", newline="\n") as file:
        file.write(json.dumps(value, indent=2, ensure_ascii=False) + "\n")


def read_release_config(root=ROOT):
    values = read_properties(root / "shared/release.properties")
    version = values["version"]
    if not re.fullmatch(VERSION, version):
        raise ValueError("Invalid release version")
    if not 1 <= int(values["androidVersionCode"]) <= 2_000_000_000:
        raise ValueError("Invalid Android version code")
    if values["prerelease"] not in ("true", "false"):
        raise ValueError("Invalid prerelease setting")
    if "-" in version and values["prerelease"] != "true":
        raise ValueError("A candidate version cannot be marked stable")
    package = read_json(root / "web/package.json")
    lock = read_json(root / "web/package-lock.json")
    if any(value != version for value in (package["version"], lock["version"], lock["packages"][""]["version"])):
        raise ValueError("Web package versions disagree with shared/release.properties")
    if not (root / f"docs/releases/v{version}.md").is_file():
        raise ValueError(f"Release notes are missing: docs/releases/v{version}.md")
    return values


def set_version(version, code, root=ROOT):
    """Changes the version of this project only.

    Replacing the old text everywhere would also hit dependencies that happen to
    have the same version, and then the lockfile no longer installs.
    """
    if not re.fullmatch(VERSION, version):
        raise ValueError("Invalid release version")
    current = int(read_properties(root / "shared/release.properties")["androidVersionCode"])
    if int(code) <= current:
        raise ValueError(f"The Android version code must be greater than {current}")
    prerelease = "true" if "-" in version else "false"
    with (root / "shared/release.properties").open("w", encoding="utf8", newline="\n") as file:
        file.write(f"version={version}\nandroidVersionCode={int(code)}\nprerelease={prerelease}\n")
    package = read_json(root / "web/package.json")
    package["version"] = version
    write_json(root / "web/package.json", package)
    lock = read_json(root / "web/package-lock.json")
    lock["version"] = lock["packages"][""]["version"] = version
    write_json(root / "web/package-lock.json", lock)


def main(arguments):
    if arguments[:1] == ["set"] and len(arguments) == 3:
        set_version(*arguments[1:])
        print(f"Now write docs/releases/v{arguments[1]}.md")
        return
    if arguments:
        raise SystemExit(__doc__)
    config = read_release_config()
    name = read_properties(ROOT / "shared/brand.properties")["displayName"]
    print("RELEASE_VERSION=" + config["version"])
    print("RELEASE_TAG=v" + config["version"])
    print(f"RELEASE_TITLE={name} {config['version']}")
    print("RELEASE_NOTES=docs/releases/v" + config["version"] + ".md")
    print("RELEASE_PRERELEASE=" + config["prerelease"])


if __name__ == "__main__":
    main(sys.argv[1:])
