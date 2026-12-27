# Fifteen-Key Ensemble

[中文](README.zh.md)

An add-on for [Music Maker](https://github.com/ercanserteli/xercamods) by xerca (mod id `xercamusic`) that is made for playing music live in Minecraft.
**Music Maker is required**, and both mods go on the client and on the server. Mod id: `fifteen_key_ensemble`.

- **15-key playing screen** for every Music Maker instrument: two octaves of the scale you pick, on Y U I O P / H J K L ; / N M , . /
- **Play along** with a score in your off hand or a nearby ensemble music box, in real time or in practice mode; the keys follow the score when it changes key
- **Multi-part scores** with a staff notation editor, and 58 public-domain tunes to find in chests, on monsters and on the end of a fishing line
- **Ensemble music box** that performs a score with all its instruments at the tempo you set, and a **metronome** to start together

The fifteen-key layout is not our invention: it is inspired by an existing game, and this mod builds on that idea.

## Supported versions

| Minecraft | Loader | Music Maker | Java |
|---|---|---|---|
| 1.20.1 | Forge | 1.2.0 or newer | 17 |
| 1.20.1 | Fabric (with Fabric API) | 1.2.0 | 17 |
| 1.21.1 | NeoForge | 1.2.1 or newer | 21 |
| 1.21.1 | Fabric (with Fabric API) | 1.2.1 or newer | 21 |

Forge 1.20.1 is the version that is play-tested. The others share the same code but have not been tested in game yet.

Need another Minecraft version or loader? [Open an issue](https://github.com/Ch3225/fifteen-key-ensemble/issues) and say which one.

## Add your own preset scores

Preset scores are plain JSON files in a data pack: `data/<namespace>/preset_scores/<id>.json`.
See the ones in `common/src/main/resources/data/fifteen_key_ensemble/preset_scores/` for the format.

## Building

Every version is its own Gradle project under `versions/`. Run Gradle in that folder with JDK 17 (Forge) or JDK 21 (Fabric, NeoForge):

```
cd versions/forge-1.20.1
./gradlew build
```

The Forge project also needs the Music Maker mod file at `versions/forge-1.20.1/libs/xercamusic-1.20.1-1.2.0.jar`; the others download it by themselves.
The mod file is written to `build/libs/`. Code shared by all versions lives in `common/`.
The two Fabric projects also use the sources of the Forge / NeoForge project for the same Minecraft version.

## Licence and credits

- Licensed under [GPL-3.0-only](LICENSE).
- Uses the instruments and sounds of Music Maker by xerca (GPL-3.0).
- Music symbols: [Bravura](https://github.com/steinbergmedia/bravura) by Steinberg (SIL Open Font License 1.1).
- Preset tunes are in the public domain. Score sources and their licences are listed in
  `common/src/main/resources/assets/fifteen_key_ensemble/licenses/MUSIC-CREDITS.txt`.
- Much of the code was written with AI assistance (Claude), designed and play-tested by the author.
