"""Measures that the plan checks share, over blocks or places of a planned structure."""


def every(places, first, last, step):
    """The places stand at one spacing from the first to the last, with none missing or added."""
    assert sorted(places) == list(range(first, last + 1, step)), sorted(places)


def mirrored(held, axis, twice):
    """Each block has the same block across from it. `twice` is the two places' sum. The measures
    of one side then hold for the other."""
    for at, block in held.items():
        across = list(at)
        across[axis] = twice - at[axis]
        assert held.get(tuple(across)) == block, (at, block, held.get(tuple(across)))
