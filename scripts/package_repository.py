#!/usr/bin/env python3
"""Package the Gradle build as a Cloudstream repository at a given HTTP(S) URL."""

import argparse
import json
import shutil
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parents[1]
PLUGIN = "BurningSeries.cs3"


def write_json(path, data):
    path.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base_url", help="HTTP(S) URL of the directory serving the repository files")
    parser.add_argument("output", type=Path, help="Directory to write the repository files to")
    args = parser.parse_args()

    base_url = args.base_url.rstrip("/")
    parsed = urlsplit(base_url)
    if parsed.scheme not in {"http", "https"} or not parsed.hostname or parsed.query or parsed.fragment:
        parser.error("base_url must be an HTTP(S) directory URL")

    plugin = ROOT / "BurningSeries" / "build" / PLUGIN
    index = ROOT / "build" / "plugins.json"
    if not plugin.is_file() or not index.is_file():
        parser.error("run ./gradlew make makePluginsJson first")
    entries = json.loads(index.read_text(encoding="utf-8"))
    if len(entries) != 1 or entries[0].get("internalName") != "BurningSeries":
        parser.error("plugins.json must contain the BurningSeries build entry")
    entries[0]["url"] = f"{base_url}/{PLUGIN}"

    args.output.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(plugin, args.output / PLUGIN)
    write_json(args.output / "plugins.json", entries)
    write_json(args.output / "repo.json", {
        "name": "Burning Series",
        "description": "Burning Series für Cloudstream",
        "manifestVersion": 1,
        "pluginLists": [f"{base_url}/plugins.json"],
    })


if __name__ == "__main__":
    main()
