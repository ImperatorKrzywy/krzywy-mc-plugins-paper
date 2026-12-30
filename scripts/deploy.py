import base64
import hashlib
import json
import os
import posixpath
import re
import stat
import sys
import uuid
from contextlib import contextmanager
from pathlib import Path
from tempfile import TemporaryDirectory
from urllib.parse import urlsplit
from zipfile import ZipFile

import paramiko
import yaml


def descriptor(file):
    with ZipFile(file) as jar:
        for path in ("paper-plugin.yml", "plugin.yml"):
            if path in jar.namelist():
                if jar.getinfo(path).file_size > 2 * 1024 * 1024:
                    raise ValueError(f"Za duży plik opisu: {path}")
                meta = yaml.load(jar.read(path), Loader=yaml.BaseLoader)
                name = meta["name"]
                if not isinstance(name, str) or not name.strip():
                    raise ValueError("Brak nazwy pluginu")
                return name.casefold(), meta.get("version")
    return None


def release_version(value):
    if not isinstance(value, str) or not re.fullmatch(r"[vV]?[0-9]+(?:\.[0-9]+)*", value.strip()):
        return None
    parts = [int(part) for part in value.strip().lstrip("vV").split(".")]
    while len(parts) > 1 and parts[-1] == 0:
        parts.pop()
    return tuple(parts)


def digest(file):
    result = hashlib.sha256()
    while chunk := file.read(1024 * 1024):
        result.update(chunk)
    return result.digest()


@contextmanager
def connect():
    host = os.environ["SFTP_HOST"]
    port = int(os.environ.get("SFTP_PORT") or 22)
    username = os.environ["SFTP_USER"]
    algorithm, key = os.environ["SFTP_HOST_KEY"].strip().split()[:2]
    host_key = paramiko.PKey.from_type_string(algorithm, base64.b64decode(key, validate=True))
    with paramiko.SSHClient() as client:
        host_id = host if port == 22 else f"[{host}]:{port}"
        client.get_host_keys().add(host_id, algorithm, host_key)
        client.connect(host, port=port, username=username, password=os.environ["SFTP_PASSWORD"],
                       look_for_keys=False, allow_agent=False, timeout=15, banner_timeout=15, auth_timeout=15)
        with client.open_sftp() as sftp:
            sftp.get_channel().settimeout(30)
            yield sftp


PACK_NAME = re.compile(r"KrzywyMC-Tekstury-([0-9]+(?:\.[0-9]+)*)\.zip")
PROPERTIES_LIMIT = 1024 * 1024
PACK_PROPERTY = re.compile(rb"^[ \t\f]*(resource-pack(?:-sha1)?)(?:[ \t\f]*[=:][ \t\f]*|[ \t\f]+)(.*)$")


def newest_pack(directory):
    assets = json.loads((directory / "release-assets.json").read_text(encoding="utf-8"))["assets"]
    choices = []
    for asset in assets:
        match = PACK_NAME.fullmatch(asset["name"])
        if match:
            choices.append((release_version(match[1]), asset["name"], asset["url"]))
    if not choices:
        raise ValueError("Wydanie nie zawiera paczki KrzywyMC-Tekstury.")
    choices.sort()
    version, name, url = choices[-1]
    if len(choices) > 1 and choices[-2][0] == version:
        raise ValueError("Wydanie zawiera kilka paczek o tej samej wersji.")
    repo = os.environ["GITHUB_REPOSITORY"]
    tag = os.environ["RELEASE_TAG"].strip()
    if url != f"https://github.com/{repo}/releases/download/{tag}/{name}":
        raise ValueError("Adres paczki nie odpowiada plikowi ze wskazanego wydania.")
    path = directory / name
    with ZipFile(path) as pack:
        if "pack.mcmeta" not in pack.namelist():
            raise ValueError(f"{name} nie jest paczką zasobów.")
    with path.open("rb") as file:
        sha1 = hashlib.file_digest(file, "sha1").hexdigest()
    return version, name, url, sha1


def properties_lines(data):
    entries = []
    continuation = False
    for line in data.splitlines(keepends=True):
        body = line.rstrip(b"\r\n")
        match = None if continuation else PACK_PROPERTY.fullmatch(body)
        continued = (len(body) - len(body.rstrip(b"\\"))) % 2 == 1
        if not continuation and body.lstrip(b" \t\f").startswith((b"#", b"!")):
            continued = False
        if match and continued:
            raise ValueError("Wielowierszowa właściwość paczki w server.properties.")
        entries.append((line, match))
        continuation = continued
    if continuation:
        raise ValueError("Ostatnia linia server.properties wymaga dokończenia.")
    return entries


def updated_properties(data, pack):
    version, name, url, sha1 = pack
    entries = properties_lines(data)
    current = {match[1]: match[2].strip() for _, match in entries if match}
    current_url = current.get(b"resource-pack", b"").decode("latin-1")
    current_version = PACK_NAME.fullmatch(posixpath.basename(urlsplit(current_url).path))
    if current_version and release_version(current_version[1]) > version:
        print(f"Pominięto {name}: serwer wskazuje nowszą paczkę.")
        return data
    changes = {b"resource-pack": url.encode("ascii"), b"resource-pack-sha1": sha1.encode("ascii")}
    if (current.get(b"resource-pack-sha1") == changes[b"resource-pack-sha1"] and current_version
            and release_version(current_version[1]) == version):
        print(f"Już ustawiona: {name}")
        return data

    newline = b"\r\n" if b"\r\n" in data else b"\n"
    result = []
    found = set()
    for line, match in entries:
        if match:
            key = match[1]
            if key not in found:
                ending = line[len(line.rstrip(b"\r\n")):]
                result.append(key + b"=" + changes[key] + ending)
                found.add(key)
        else:
            result.append(line)
    for key, value in changes.items():
        if key in found:
            continue
        if result and not result[-1].endswith((b"\r", b"\n")):
            result.append(newline)
        result.append(key + b"=" + value + newline)
    print(f"Paczka zasobów: {name} → server.properties")
    return b"".join(result)


def append_pack_plan(sftp, directory, pack, staging, plan):
    remote = posixpath.join(directory, "server.properties")
    metadata = sftp.lstat(remote)
    if not stat.S_ISREG(metadata.st_mode) or metadata.st_size > PROPERTIES_LIMIT:
        raise ValueError("server.properties musi być zwykłym plikiem w katalogu serwera.")
    with sftp.open(remote, "rb") as file:
        current = file.read(PROPERTIES_LIMIT + 1)
    if len(current) > PROPERTIES_LIMIT:
        raise ValueError("server.properties przekracza limit rozmiaru.")
    updated = updated_properties(current, pack)
    if updated != current:
        local = Path(staging, "server.properties")
        local.write_bytes(updated)
        plan.append((local, remote, [remote]))
    return remote, current


def deploy(sftp, directory, candidates, apply, pack, staging):
    plugins = posixpath.join(directory, "plugins")
    existing = {}
    paths = {}
    for entry in sftp.listdir_attr(plugins) if candidates else ():
        remote = posixpath.join(plugins, entry.filename)
        paths[entry.filename] = remote
        if entry.filename.lower().endswith(".jar"):
            if not stat.S_ISREG(entry.st_mode):
                raise ValueError(f"JAR nie jest zwykłym plikiem: {remote}")
            with sftp.open(remote, "rb") as jar:
                try:
                    metadata = descriptor(jar)
                except (ValueError, KeyError, TypeError, yaml.YAMLError) as exc:
                    raise ValueError(f"{entry.filename}: {exc}") from exc
            if metadata:
                name, version = metadata
                existing.setdefault(name, []).append((remote, version))

    plan = []
    for name, (local, version) in candidates.items():
        remote = posixpath.join(plugins, local.name)
        installed_versions = existing.get(name, [])
        previous = [path for path, _ in installed_versions]
        if local.name in paths and remote not in previous:
            raise ValueError(f"Kolizja nazwy pliku: {remote}")
        if previous == [remote]:
            with local.open("rb") as new, sftp.open(remote, "rb") as old:
                if digest(new) == digest(old):
                    print(f"Już wgrany: {local.name}")
                    continue
        incoming = release_version(version)
        for _, installed_version in installed_versions:
            current = release_version(installed_version)
            if current is None or incoming is None:
                print(f"Pominięto {local.name}: nie można bezpiecznie porównać wersji {installed_version!r} → {version!r}.")
                break
            if current > incoming:
                print(f"Pominięto {local.name}: na serwerze jest nowsza wersja {installed_version} (w wydaniu: {version}).")
                break
        else:
            print(f"{'Aktualizacja' if previous else 'Nowy plugin'}: {local.name}")
            plan.append((local, remote, previous))
    properties = append_pack_plan(sftp, directory, pack, staging, plan) if pack else None
    if not apply or not plan:
        return

    backup = posixpath.join(directory, "krzywy-plugin-backup-" + uuid.uuid4().hex)
    sftp.mkdir(backup)
    print(f"Kopia poprzednich plików: {backup}", flush=True)
    for local, _, _ in plan:
        staged = posixpath.join(backup, local.name + ".pending")
        sftp.put(str(local), staged)
        with local.open("rb") as source, sftp.open(staged, "rb") as uploaded:
            if digest(source) != digest(uploaded):
                raise IOError(f"Niezgodna suma pliku {local.name}")
    moved = []
    installed = []
    try:
        for local, remote, previous in plan:
            if properties and remote == properties[0]:
                with sftp.open(remote, "rb") as config:
                    if config.read(PROPERTIES_LIMIT + 1) != properties[1]:
                        raise IOError("server.properties zmienił się w trakcie wdrażania.")
            for path in previous:
                saved = posixpath.join(backup, posixpath.basename(path))
                sftp.rename(path, saved)
                moved.append((saved, path))
            staged = posixpath.join(backup, local.name + ".pending")
            sftp.rename(staged, remote)
            installed.append((remote, staged))
    except Exception:
        for source, target in reversed(moved + installed):
            try:
                sftp.rename(source, target)
            except OSError:
                print(f"Przywróć ręcznie: {source} → {target}", flush=True)
        raise


def main():
    candidates = {}
    download = Path(sys.argv[1])
    pack = newest_pack(download) if (download / "release-assets.json").is_file() else None
    for jar in sorted(download.glob("*.jar")):
        with jar.open('rb') as file:
            metadata = descriptor(file)
        if not metadata or metadata[0] in candidates:
            raise ValueError(f"Brak unikalnej nazwy pluginu: {jar.name}")
        name, version = metadata
        candidates[name] = (jar, version)
    if not candidates and not pack:
        raise ValueError("Brak plików do wdrożenia")
    root = os.environ.get("SFTP_ROOT") or "/"
    with TemporaryDirectory() as staging, connect() as sftp:
        deploy(sftp, root, candidates, os.environ.get("APPLY") == "true", pack, staging)


if __name__ == "__main__":
    main()
