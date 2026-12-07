#!/usr/bin/env python3
"""Puts the Prometheus loader and this patch into a Lunar Client data folder lunar_client.py fetched.

  lunar_profile.py <dir> <patch jar> <loader dir>

<loader dir> holds stage 0 (prometheus-*-minecraft.jar), prometheus-core.jar and patches.json, as prometheus-minecraft
builds them. The game only gets stage 0, in the mods folder Lunar reads for its version (<dir>/mods/<module>-<version>/,
under ichor.fabric.localModPath). The core and the patch come from their paths, given as JVM arguments in
<dir>/prometheus.args (for lunar_client.py command --jvm), with the prometheus folder at <dir>/prometheus: the core
reads patches.json from its cache, offline, and the patch saves there, never in a real Prometheus folder.
"""
import glob
import json
import os
import shutil
import sys


def main(argv):
    if len(argv) != 3:
        raise SystemExit(__doc__)
    root, patch, loader = (os.path.abspath(path) for path in argv)
    with open(os.path.join(root, "launch.json")) as source:
        meta = json.load(source)["prometheus"]
    stage0 = [jar for jar in glob.glob(os.path.join(loader, "prometheus-*-minecraft.jar"))]
    if len(stage0) != 1:
        raise SystemExit("expected one stage 0 jar in %s, found %s" % (loader, stage0))

    mods = os.path.join(root, "mods", "%s-%s" % (meta["module"], meta["version"]))
    shutil.rmtree(mods, ignore_errors=True)
    os.makedirs(mods)
    shutil.copy(stage0[0], mods)

    folder = os.path.join(root, "prometheus")
    os.makedirs(os.path.join(folder, "cache"), exist_ok=True)
    shutil.copy(os.path.join(loader, "patches.json"), os.path.join(folder, "cache", "patches.json"))

    with open(os.path.join(root, "prometheus.args"), "w") as out:
        out.write("\n".join([
            "-Dprometheus.folder=" + folder,
            "-Dprometheus.offline=true",
            "-Dprometheus.core.path=" + os.path.join(loader, "prometheus-core.jar"),
            "-Dprometheus.patch.minecraft-lunar.path=" + patch,
        ]) + "\n")
    print("%s in %s, core and patch from their paths, prometheus folder %s" % (os.path.basename(stage0[0]), mods,
                                                                             folder))


if __name__ == "__main__":
    main(sys.argv[1:])
