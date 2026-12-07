import base64
import hashlib
import os
import posixpath
import re
import stat
import sys
import uuid
from contextlib import contextmanager
from pathlib import Path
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


def deploy(sftp, directory, candidates, apply):
    plugins = posixpath.join(directory, "plugins")
    existing = {}
    paths = {}
    for entry in sftp.listdir_attr(plugins):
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
    if not apply or not plan:
        return

    backup = posixpath.join(directory, "krzywy-plugin-backup-" + uuid.uuid4().hex)
    sftp.mkdir(backup)
    print(f"Kopia poprzednich JAR-ów: {backup}", flush=True)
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
    for jar in sorted(Path(sys.argv[1]).glob("*.jar")):
        with jar.open('rb') as file:
            metadata = descriptor(file)
        if not metadata or metadata[0] in candidates:
            raise ValueError(f"Brak unikalnej nazwy pluginu: {jar.name}")
        name, version = metadata
        candidates[name] = (jar, version)
    if not candidates:
        raise ValueError("Brak plików JAR")
    root = os.environ.get("SFTP_ROOT") or "/"
    with connect() as sftp:
        deploy(sftp, root, candidates, os.environ.get("APPLY") == "true")


if __name__ == "__main__":
    main()
