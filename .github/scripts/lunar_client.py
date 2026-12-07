#!/usr/bin/env python3
"""Lunar Client without its launcher, for CI.

  fetch <version> <module> <dir>   ask Lunar's launch API for a build and download it into <dir>
  jar <version> <module> <file>     download only that build's lunar.jar to <file> (to compile the patch against)
  targets                           print, as JSON, every version and mod loader Lunar ships that the patch can run in:
                                    its Forge and Fabric modules (the others load no mods), releases only
  command <dir> [--jvm FILE]... [game args...]
                                    print the JVM command that starts it (one argument per line), with the JVM
                                    arguments in each FILE (one per line, e.g. lunar_fake.py's jvm.args) added

<version> is a Minecraft version (1.8.9, 1.21.11), <module> Lunar's loader for it (forge, fabric).
Everything lives in <dir>, Lunar's data folder (-Dlunar.dataDir): launch.json, the jars and external files in
offline/multiver/ (where Lunar looks for them), natives/, textures/ (cosmetic, emote, spray and badge indexes), jre/.
Nothing in ~/.lunarclient is read or written. Only the standard library, so it runs on any runner.
"""
import hashlib
import io
import json
import os
import platform
import shutil
import sys
import tarfile
import urllib.request
import uuid
import zipfile
from concurrent.futures import ThreadPoolExecutor

LAUNCH_API = "https://api.lunarclientprod.com/launcher/launch"
VERSIONS_API = "https://api.lunarclientprod.com/launcher/metadata/versions/lunar?branch=master"
MOD_LOADERS = ("forge", "fabric")
LAUNCHER_VERSION = "3.8.5"
USER_AGENT = "Lunar Client Launcher v" + LAUNCHER_VERSION
MAIN_CLASS = "com.moonsworth.lunar.genesis.Genesis"


def lunar_os():
    return {"win32": "win32", "darwin": "darwin"}.get(sys.platform, "linux")


def request(url, data=None):
    headers = {"User-Agent": USER_AGENT}
    if data is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(data).encode()
    with urllib.request.urlopen(urllib.request.Request(url, data, headers), timeout=120) as response:
        return response.read()


def launch_data(version, module):
    """A fresh, random installation every time: nothing ties a CI run to anyone."""
    body = {
        "hwid": str(uuid.uuid4()), "hwid_private": str(uuid.uuid4()), "installation_id": str(uuid.uuid4()),
        "os": lunar_os(), "os_release": platform.release(), "arch": "x64",
        "launcher_version": LAUNCHER_VERSION, "version": version, "branch": "master",
        "launch_type": "OFFLINE", "module": module,
    }
    data = json.loads(request(LAUNCH_API, body))
    if not data.get("success"):
        raise SystemExit("launch API refused %s %s: %s" % (version, module, json.dumps(data)[:500]))
    return data


def download(url, sha1):
    data = request(url)
    actual = hashlib.sha1(data).hexdigest()
    if sha1 and actual != sha1:
        raise SystemExit("sha1 mismatch for %s: expected %s, got %s" % (url, sha1, actual))
    return data


def textures(spec, folder):
    """Lunar's textures index: one '<path> <sha1> <size> <mtime>' line per file, served from baseUrl + sha1. The
    cosmetic, emote, spray and badge lists are in it. The JIT index (textures fetched as they're needed) is saved as
    assets/lunar/jit_index."""
    index = download(spec["indexUrl"], spec.get("indexSha1")).decode()
    entries = [line.split(" ") for line in index.splitlines() if line.strip()]

    def save(entry):
        path, sha1 = entry[0], entry[1]
        target = os.path.join(folder, *path.split("/"))
        os.makedirs(os.path.dirname(target), exist_ok=True)
        with open(target, "wb") as out:
            out.write(download(spec["baseUrl"] + sha1, sha1))

    with ThreadPoolExecutor(16) as pool:
        list(pool.map(save, entries))
    jit = download(spec["jitIndexUrl"], spec.get("jitIndexSha1"))
    target = os.path.join(folder, "assets", "lunar", "jit_index")
    os.makedirs(os.path.dirname(target), exist_ok=True)
    with open(target, "wb") as out:
        out.write(jit)


def fetch(version, module, root):
    data = launch_data(version, module)
    multiver = os.path.join(root, "offline", "multiver")
    natives = os.path.join(root, "natives")
    os.makedirs(multiver, exist_ok=True)
    os.makedirs(natives, exist_ok=True)
    for artifact in data["launchTypeData"]["artifacts"]:
        kind = artifact["type"]
        body = download(artifact["url"], artifact.get("sha1"))
        if kind == "NATIVES":
            with zipfile.ZipFile(io.BytesIO(body)) as archive:
                archive.extractall(natives)
        else:
            target = os.path.join(multiver, *artifact["name"].split("/"))
            os.makedirs(os.path.dirname(target), exist_ok=True)
            with open(target, "wb") as out:
                out.write(body)
    for name in os.listdir(natives):
        path = os.path.join(natives, name)
        if os.path.isfile(path):
            os.chmod(path, 0o755)

    textures(data["textures"], os.path.join(root, "textures"))

    jre = data["jre"]
    archive = request(jre["download"]["url"])
    jre_dir = os.path.join(root, "jre")
    shutil.rmtree(jre_dir, ignore_errors=True)
    if jre["download"]["extension"] == "zip":
        with zipfile.ZipFile(io.BytesIO(archive)) as zipped:
            zipped.extractall(jre_dir)
    else:
        with tarfile.open(fileobj=io.BytesIO(archive)) as tarred:
            tarred.extractall(jre_dir)
    java = os.path.join(jre_dir, *jre["executablePathInArchive"])
    if lunar_os() == "win32" and not java.endswith(".exe"):
        java += ".exe"
    # javaw.exe (Lunar's choice on Windows) has no console: the game's output would be lost.
    console = os.path.join(os.path.dirname(java), "java.exe")
    if java.endswith("javaw.exe") and os.path.isfile(console):
        java = console
    os.chmod(java, 0o755)

    data["prometheus"] = {"version": version, "module": module, "java": os.path.abspath(java)}
    with open(os.path.join(root, "launch.json"), "w") as out:
        json.dump(data, out, indent=1)
    print("Lunar %s %s: %d artifacts in %s" % (version, module, len(data["launchTypeData"]["artifacts"]), root))


def targets():
    """What Lunar's launcher offers: each Minecraft version's modules. Release candidates, pre-releases and snapshots
    ("26.4-rc-1") are left out."""
    data = json.loads(request(VERSIONS_API))
    found = []
    for major in data["versions"]:
        for version in major["subversions"]:
            if not all(part.isdigit() for part in version["id"].split(".")):
                continue
            for module in version.get("modules", []):
                if module["id"] in MOD_LOADERS:
                    found.append({"version": version["id"], "module": module["id"]})
    if not found:
        raise SystemExit("Lunar's versions metadata lists no Forge or Fabric version")
    found.sort(key=lambda target: ([int(part) for part in target["version"].split(".")], target["module"]))
    print(json.dumps(found))


def jar(version, module, target):
    data = launch_data(version, module)
    for artifact in data["launchTypeData"]["artifacts"]:
        if artifact["name"] == "lunar.jar":
            body = download(artifact["url"], artifact.get("sha1"))
            os.makedirs(os.path.dirname(os.path.abspath(target)), exist_ok=True)
            with open(target, "wb") as out:
                out.write(body)
            print("lunar.jar of Lunar %s %s: %s" % (version, module, target))
            return
    raise SystemExit("Lunar %s %s has no lunar.jar" % (version, module))


def command(root, extra):
    root = os.path.abspath(root)
    jvm = []
    while extra[:1] == ["--jvm"] and len(extra) >= 2:
        with open(extra[1]) as source:
            jvm += [line.strip() for line in source if line.strip()]
        extra = extra[2:]
    with open(os.path.join(root, "launch.json")) as source:
        data = json.load(source)
    meta = data["prometheus"]
    artifacts = data["launchTypeData"]["artifacts"]
    multiver = os.path.join(root, "offline", "multiver")
    class_path = [a["name"] for a in artifacts if a["type"] == "CLASS_PATH"]
    external = [a["name"] for a in artifacts if a["type"] == "EXTERNAL_FILE"]
    game_dir = os.path.join(root, "game")
    os.makedirs(game_dir, exist_ok=True)
    os.makedirs(os.path.join(root, "mods"), exist_ok=True)
    minor = ".".join(meta["version"].split(".")[:2])
    args = [meta["java"]] + data["jre"].get("extraArguments", []) + jvm + [
        "-Dlunar.dataDir=" + root,
        "-Dichor.fabric.localModPath=" + os.path.join(root, "mods"),
        "-Djava.library.path=" + os.path.join(root, "natives"),
        "-Dichor.logsFile=" + os.path.join(game_dir, "ichor-boot.log"),
        "-cp", os.pathsep.join(os.path.join(multiver, name) for name in class_path),
        MAIN_CLASS,
        "--version", meta["version"],
        "--accessToken", "0",
        "--userProperties", "{}",
        "--assetIndex", minor,
        "--gameDir", game_dir,
        "--texturesDir", os.path.join(root, "textures"),
        "--uiDir", os.path.join(root, "ui"),
        "--webosrDir", os.path.join(root, "natives"),
        "--launcherVersion", LAUNCHER_VERSION,
        "--hwid", str(uuid.uuid4()),
        "--installationId", str(uuid.uuid4()),
        "--width", "854", "--height", "480",
        "--workingDirectory", multiver,
        "--classpathDir", multiver,
        "--ichorClassPath", ",".join(class_path),
        "--ichorExternalFiles", ",".join(external),
    ] + extra
    print("\n".join(args))


def main(argv):
    if len(argv) >= 4 and argv[0] == "fetch":
        fetch(argv[1], argv[2], argv[3])
    elif argv == ["targets"]:
        targets()
    elif len(argv) >= 4 and argv[0] == "jar":
        jar(argv[1], argv[2], argv[3])
    elif len(argv) >= 2 and argv[0] == "command":
        command(argv[1], argv[2:])
    else:
        raise SystemExit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
