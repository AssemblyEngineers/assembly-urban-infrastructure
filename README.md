<h1>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/urban-infrastructure-dark.svg">
    <img src="docs/images/urban-infrastructure-light.svg" alt="Urban Infrastructure" height="72">
  </picture>
</h1>

[![CI status](https://img.shields.io/github/actions/workflow/status/AssemblyEngineers/assembly-urban-infrastructure/verify.yml?branch=main&label=CI)](https://github.com/AssemblyEngineers/assembly-urban-infrastructure/actions/workflows/verify.yml?query=branch%3Amain)
[![Latest release](https://img.shields.io/github/v/release/AssemblyEngineers/assembly-urban-infrastructure?filter=!*api*&label=release&color=c93a28)](https://github.com/AssemblyEngineers/assembly-urban-infrastructure/releases)
[![Apache License 2.0](https://img.shields.io/github/license/AssemblyEngineers/assembly-urban-infrastructure?label=license&color=blue)](LICENSE)

Urban Infrastructure builds what a city needs besides its buildings, in Minecraft. You draw the line
of a bridge, and it finds the riverbed, stands the piers on rock and steps the deck where it climbs.
It is an extension for [Assembly Engine](https://github.com/AssemblyEngineers/assembly-engine), which shows you every block before it
changes one.

[Your first bridge](https://assemblyengine.org/docs/latest/guides/infrastructure/) ·
[Reference](docs/reference.md) ·
[Releases](https://github.com/AssemblyEngineers/assembly-urban-infrastructure/releases)

| Arch bridge | Suspension bridge | Truss bridge |
| :---: | :---: | :---: |
| <img src="docs/images/infra-arch.webp" width="270" alt="An arch bridge over a river"> | <img src="docs/images/infra-suspension.webp" width="270" alt="A suspension bridge with two white towers"> | <img src="docs/images/infra-truss.webp" width="270" alt="A long truss bridge over a lake"> |
| **Canal lock** | **Dam** | **Retaining wall** |
| <img src="docs/images/infra-lock.webp" width="270" alt="A canal lock on a slope"> | <img src="docs/images/infra-dam.webp" width="270" alt="A dam holding back a reservoir"> | <img src="docs/images/infra-wall.webp" width="270" alt="A retaining wall that steps with the ground"> |

## What it builds

- Bridges on piers or arches, between trusses, or hanging from cables
- Walls that hold a bank, stand free, or hold water as a quay or a dam
- Tunnels, bored through rock or built as a covered box
- Sewers, service tunnels and drains
- Canal locks, culverts and weirs
- Rows of lamps, pylons, bollards and other things you set out again and again

No look is fixed. A type says how a structure is made, and a kit says which blocks its parts are.
Start with the ones that come with the extension, then
[design your own](https://assemblyengine.org/docs/latest/guides/design-a-bridge/) in a text file.

## What it looks like

A bridge over a lake, seven blocks wide, with at least three blocks clear over the water:

```
settings urban_infrastructure {
  clear_over_water = 3
}

bridge lake_bridge {
  path = [[72, -45, 54], [72, -42, 72], [72, -42, 98], [72, -45, 116]]
  width = 7
  in_water = yes
}
```

You give the line people walk on. The extension works out the piers, the footings and the steps.

## Your first bridge

[Build a bridge](https://assemblyengine.org/docs/latest/guides/infrastructure/) installs the extension and crosses a practice lake. You
need [`ae`](https://assemblyengine.org/docs/latest/guides/first-plan/) and [Earthworks](https://github.com/AssemblyEngineers/assembly-earthworks), which this extension
builds on. [Assembly Studio](https://github.com/AssemblyEngineers/assembly-studio) lets you look at each result before you accept it.

The reference has [a longer first bridge](docs/reference.md#your-first-bridge): a stone arch on a
server of your own, which you then change, take out and roll back.

## Status

Urban Infrastructure is under active development. Try it on a copy of your world first, and keep a backup.
Report a bug or suggest an idea in the [issues](https://github.com/AssemblyEngineers/assembly-urban-infrastructure/issues).

## Working on Urban Infrastructure

You need Java 25, Python 3.10 or newer, and a GitHub token that can read packages. The full build also
needs the Engine runtime. [Build and check](docs/reference.md#build-and-check) explains each.

- [Reference](docs/reference.md): every kind of structure, its limits, building, testing and the API
  for other extensions
- [Write your own type](docs/your-own-type.md) and the [contract for types](docs/types.md)
- [The kits](docs/kits.md): each part of the two that come with the extension
- [Saved formats](docs/formats.md): the files a solver saves its answer in
- [Contributor instructions](AGENTS.md): the rules of this repository

## License

[Apache License 2.0](LICENSE)
