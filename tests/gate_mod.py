"""Build the sync mod of the pinned Engine revision, from a private clone of the Engine source."""

from pathlib import Path
import shutil
import subprocess

from fixture_runtime import PIN, ROOT, sha
from gate_rules import PREFIX, require_no_credentials

MODULE = "sync-mod-1.20.1"
BUILD_TIMEOUT_SECONDS = 3600


def default_engine_source(root=ROOT):
    """The `assembly-engine` directory beside this repository's main checkout.

    A linked worktree shares the main checkout's Git directory, so this finds the same place from
    both.
    """
    common = git(root, "rev-parse", "--path-format=absolute", "--git-common-dir")
    return Path(common).parent.parent / "assembly-engine"


def git(directory, *arguments):
    result = subprocess.run(
        ["git", "-C", str(directory), *arguments],
        capture_output=True,
        text=True,
        timeout=600,
        check=True,
    )
    return result.stdout.strip()


def sync_mod(work, source=None, revision=PIN["revision"]):
    """The mod jar built from the revision, and its digest. A finished build is used again."""
    if source:
        require_no_credentials(source)
    jar = work / "mod" / revision / "assembly-sync.jar"
    record = jar.with_suffix(".sha256")
    if jar.is_file() and record.is_file() and sha(jar.read_bytes()) == record.read_text():
        return jar, record.read_text()

    checkout = clone(work / "engine" / revision, source or default_engine_source(), revision)
    built = build(checkout, work / "mod" / revision)

    jar.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(built, jar)
    digest = sha(jar.read_bytes())
    record.write_text(digest)
    return jar, digest


def clone(checkout, source, revision):
    """A detached checkout of the revision. The source repository is only read.

    It is made under a temporary name of the gate's own and renamed once complete, so an
    interrupted clone leaves nothing that a later run takes for the checkout.
    """
    if not (checkout / ".git").is_dir():
        checkout.parent.mkdir(parents=True, exist_ok=True)
        partial = checkout.with_name(f"{checkout.name}.{PREFIX}-partial")
        if partial.exists():
            shutil.rmtree(partial)
        try:
            subprocess.run(
                ["git", "clone", "--quiet", "--no-checkout", str(source), str(partial)],
                timeout=1800,
                check=True,
            )
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
            # Both errors quote the command line, and with it the source.
            raise ValueError("git could not clone the Engine source") from None
        git(partial, "checkout", "--quiet", "--detach", revision)
        partial.rename(checkout)

    head = git(checkout, "rev-parse", "HEAD")
    if head != revision or git(checkout, "status", "--porcelain", "--untracked-files=no"):
        raise ValueError(
            f"{checkout} is not a clean checkout of {revision}. Move it away and run again."
        )
    return checkout


def build(checkout, log_directory):
    """Run the Engine's own wrapper and return the one jar Fabric loads."""
    log_directory.mkdir(parents=True, exist_ok=True)
    log = log_directory / "build.log"
    engine = checkout / "engine"
    print("building the sync mod, log in", log, flush=True)
    with log.open("wb") as output:
        result = subprocess.run(
            [str(engine / "gradlew"), "--console=plain", f":{MODULE}:remapJar"],
            cwd=engine,
            stdout=output,
            stderr=subprocess.STDOUT,
            timeout=BUILD_TIMEOUT_SECONDS,
            check=False,
        )
    if result.returncode:
        raise ValueError(f"The sync mod build failed, see {log}")

    jars = [
        jar
        for jar in sorted((engine / MODULE / "build/libs").glob("*.jar"))
        if not jar.stem.endswith(("-sources", "-dev"))
    ]
    if len(jars) != 1:
        raise ValueError(f"Expected one mod jar from {MODULE}, found {[jar.name for jar in jars]}")
    return jars[0]
