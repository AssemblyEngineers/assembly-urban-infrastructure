"""Publish a verified site while keeping the previous one usable if installation fails."""

from contextlib import contextmanager
import fcntl
import os
from pathlib import Path
import shutil
import tempfile


OWNERSHIP_MARKER = ".infrastructure-fixture"


def _published(directory):
    """Whether a site stands here. Only a directory this module wrote may be read or removed."""
    if not os.path.lexists(directory):
        return False
    marker = directory / OWNERSHIP_MARKER
    if directory.is_symlink() or marker.is_symlink() or not marker.is_file():
        raise ValueError(f"Refusing to use a directory that is not a fixture site: {directory}")
    return True


@contextmanager
def _publication_lock(target, mode):
    lock = target.with_name(f".{target.name}.lock")
    flags = os.O_RDWR | os.O_CREAT | os.O_NOFOLLOW
    with os.fdopen(os.open(lock, flags, 0o600), "r+b") as held:
        fcntl.flock(held, mode)
        yield


@contextmanager
def private_site(target):
    """Copy the published site, so a test can edit it without changing the fixture."""
    with tempfile.TemporaryDirectory() as folder:
        site = Path(folder).resolve() / "site"
        with _publication_lock(target, fcntl.LOCK_SH):
            if not _published(target):
                raise ValueError(f"No fixture site at {target}")
            shutil.copytree(target, site)
        yield site


@contextmanager
def staging_site(target):
    """Build beside the target and rename into place only when the caller finishes without error."""
    target = Path(os.path.abspath(target))
    target.parent.mkdir(parents=True, exist_ok=True)
    previous = target.with_name(f".{target.name}.previous")
    with _publication_lock(target, fcntl.LOCK_EX):
        # A stopped process may have left the old site beside the target.
        if _published(previous) and not _published(target):
            previous.rename(target)
        replacing = _published(target)

        with tempfile.TemporaryDirectory(prefix=f".{target.name}.", dir=target.parent) as folder:
            # An old site is deleted from here, under a name no later run reads. Deleting it in
            # place could stop after its marker is gone, and every later run would refuse it.
            discarded = Path(folder).resolve() / "discarded"
            if _published(previous):
                previous.rename(discarded)
                shutil.rmtree(discarded)

            site = Path(folder).resolve() / "site"
            site.mkdir()
            yield site

            (site / OWNERSHIP_MARKER).touch()
            if _published(target) != replacing:
                raise ValueError(f"The fixture site changed during installation: {target}")
            if replacing:
                target.rename(previous)
            try:
                site.rename(target)
            except BaseException:
                if replacing:
                    previous.rename(target)
                raise
            if replacing:
                previous.rename(discarded)
