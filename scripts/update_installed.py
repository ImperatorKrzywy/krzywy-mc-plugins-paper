"""Find newer releases for installed plugins and apply them via the existing deployer."""
import hashlib
import json
import os
import posixpath
import re
import stat
import tempfile
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode, urlsplit
from urllib.request import Request, urlopen
from zipfile import ZipFile

import yaml

from deploy import connect, deploy, descriptor, release_version


MODRINTH = "https://api.modrinth.com/v2"
REPO = "https://api.github.com/repos/ImperatorKrzywy/krzywy-mc-plugins-paper"
SOURCE = {
    "authme": "9js4IEHC",
    "viaversion": "P1OZGk5p",
    "griefprevention": "O4o4mKaq",
    "worldedit": "1u6JkXh5",
    "chunky": "fALzjamp",
    "discordsrv": "UmLGoGij",
    "essentials": "hXiIvTyT",
    "luckperms": "Vebnzrzj",
    "placeholderapi": "lKEzGugV",
    "skinsrestorer": "TsLS8Py5",
    "stellarprotect": "l3Dexbwu",
    "vaultunlocked": "ayRaM8J7",
}
UPDATER = {"geyser", "geyser-spigot", "floodgate", "geyserupdater"}
OWN = {"krzywycoins", "krzywyevents", "krzywyitems", "krzywylootboxes", "krzywyscoreboard"}
LOADERS = {"paper", "spigot", "bukkit"}


def api(url, data=None):
    headers = {"User-Agent": "ImperatorKrzywy/plugin-updater", "Accept": "application/json"}
    if url.startswith(REPO + "/") and os.environ.get("GH_TOKEN"):
        headers["Authorization"] = "Bearer " + os.environ["GH_TOKEN"]
    if data is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(data).encode()
    with urlopen(Request(url, data=data, headers=headers), timeout=20) as response:
        return json.load(response)


def inventory(sftp, root):
    installed = {}
    folder = posixpath.join(root, "plugins")
    for entry in sftp.listdir_attr(folder):
        if not entry.filename.lower().endswith(".jar") or not stat.S_ISREG(entry.st_mode):
            continue
        with sftp.open(posixpath.join(folder, entry.filename), "rb") as jar:
            metadata = descriptor(jar)
            if metadata is None:
                continue
            name, version = metadata
            jar.seek(0)
            checksum = hashlib.sha512()
            while chunk := jar.read(1024 * 1024):
                checksum.update(chunk)
        installed.setdefault(name, []).append((version, checksum.hexdigest()))
    return installed


def download(url, checksum, algorithm, allowed, path):
    if urlsplit(url).scheme != "https" or urlsplit(url).hostname not in allowed:
        raise ValueError("nieoczekiwane źródło pliku")
    result = hashlib.new(algorithm)
    size = 0
    with urlopen(Request(url, headers={"User-Agent": "ImperatorKrzywy/plugin-updater"}),
                 timeout=25) as source, path.open("wb") as file:
        while chunk := source.read(1024 * 1024):
            size += len(chunk)
            if size > 200 * 1024 * 1024:
                raise ValueError("JAR przekracza 200 MB")
            result.update(chunk)
            file.write(chunk)
    if not checksum or result.hexdigest() != checksum:
        raise ValueError("niezgodna lub nieudostępniona suma kontrolna")


def resolve_projects(installed):
    hashes = [checksum for name, jars in installed.items() if name not in UPDATER | OWN
              for _, checksum in jars]
    indexed = api(MODRINTH + "/version_files", {"hashes": hashes, "algorithm": "sha512"}) if hashes else {}
    projects = dict(SOURCE)
    versions = {}
    for name, jars in installed.items():
        for _, checksum in jars:
            identity = indexed.get(checksum)
            if identity:
                projects.setdefault(name, identity["project_id"])
                versions.setdefault(identity["project_id"], set()).add(identity["id"])
    return projects, versions


def mod_candidate(name, project, installed_projects, installed_versions, game, folder):
    query = urlencode({"game_versions": json.dumps([game]), "loaders": json.dumps(sorted(LOADERS))})
    releases = api(f"{MODRINTH}/project/{project}/version?{query}")
    releases = sorted(releases, key=lambda version: ("paper" in version["loaders"], version["date_published"]),
                      reverse=True)
    for release in releases[:12]:
        if release["version_type"] != "release" or game not in release["game_versions"]:
            continue
        if not LOADERS.intersection(release["loaders"]):
            continue
        if any(dependency.get("version_id") not in installed_versions.get(dependency.get("project_id"), set())
               if dependency.get("version_id") else dependency.get("project_id") not in installed_projects
               for dependency in release["dependencies"] if dependency["dependency_type"] == "required"):
            continue
        files = [file for file in release["files"] if file["filename"].lower().endswith(".jar")]
        if not files:
            continue
        file = next((file for file in files if file["primary"]), files[0])
        path = folder / (name + "-modrinth.jar")
        download(file["url"], file["hashes"]["sha512"], "sha512", {"cdn.modrinth.com"}, path)
        with path.open("rb") as jar:
            metadata = descriptor(jar)
        if metadata and metadata[0] == name:
            return path, metadata[1]
    return None


def own_candidate(name, release, game, folder):
    for asset in release.get("assets", []):
        if not re.fullmatch(re.escape(name) + r"-[0-9.]+\.jar", asset["name"], re.IGNORECASE):
            continue
        algorithm, _, checksum = (asset.get("digest") or "").partition(":")
        if algorithm != "sha256":
            return None
        path = folder / asset["name"]
        download(asset["browser_download_url"], checksum, algorithm, {"github.com"}, path)
        with ZipFile(path) as jar:
            data = yaml.load(jar.read("plugin.yml"), Loader=yaml.BaseLoader)
        if data.get("api-version") == game and data.get("name", "").casefold() == name:
            return path, data.get("version")
    return None


def main():
    root = os.environ.get("SFTP_ROOT") or "/"
    game = os.environ["MINECRAFT_VERSION"]
    apply = os.environ.get("APPLY") == "true"
    with connect() as sftp, tempfile.TemporaryDirectory() as temporary:
        installed = inventory(sftp, root)
        projects, versions = resolve_projects(installed)
        own = api(REPO + "/releases/latest") if OWN.intersection(installed) else {}
        installed_projects = {projects[name] for name in installed if name in projects}
        candidates = {}
        for name, jars in sorted(installed.items()):
            current = jars[0][0]
            print(f"{name} ({current}): ", end="", flush=True)
            if name in UPDATER:
                print("obsługuje GeyserUpdater")
                continue
            if len(jars) != 1 or release_version(current) is None:
                print("ręczna kontrola — kilka JAR-ów lub wersja nienumeryczna")
                continue
            try:
                if name in OWN:
                    result = own_candidate(name, own, game, Path(temporary))
                elif name in projects:
                    result = mod_candidate(name, projects[name], installed_projects, versions, game, Path(temporary))
                else:
                    print("ręczna kontrola — brak rozpoznanego źródła")
                    continue
            except (OSError, ValueError, KeyError) as error:
                print(f"pominięto — {error}")
                continue
            if result is None or release_version(result[1]) is None:
                print(f"brak potwierdzonego wydania dla Paper {game}")
            elif release_version(result[1]) > release_version(current):
                candidates[name] = result
                print(f"aktualizacja do {result[1]}")
            else:
                print("brak nowszego zgodnego wydania")
        if candidates:
            deploy(sftp, root, candidates, apply)
        else:
            print("Brak aktualizacji do wgrania.")
        if not apply:
            print("Podgląd — pliki na serwerze nie zostały podmienione.")


if __name__ == "__main__":
    main()
