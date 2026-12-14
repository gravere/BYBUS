# Third-Party Notices

This repository combines original project code with third-party source code,
binary components, fonts, and artwork. The root `GPL-3.0` license applies only
to material for which the project authors have the right to grant that license.
Third-party material remains under its own license or copyright terms.

## Limbus resource archive interoperability

- Source: [BBBEANNN/limbusZhCN](https://github.com/BBBEANNN/limbusZhCN)
- Revision: `7c3cdb14fe439a706122eb657645b47499265ef1`
- Adapted files: `GameResourceTransfer.kt`, `GameResourceTransferTest.kt`
- License: GPL-3.0; see the repository's `LICENSE`.

The resource-only `limbus-resources-v1` format is retained for importing exported
game assets across compatible containers. It does not contain account data.

## VirtualApp

- Location: `third_party/virtualapp-upstream/`
- Source: <https://github.com/ServenScorpion/VirtualApp>
- Pinned revision: `ae7c4275096b6614fa1aa7befe326630fd3f8833`
- Import record: `third_party/virtualapp-upstream/UPSTREAM.txt`

The pinned upstream revision does not contain a repository-level license file.
Some individual files contain Apache-2.0, MIT, Android Open Source Project, or
other copyright/license headers, which remain in force. The root GPL license
does not purport to relicense files for which the repository owner does not own
the copyright. Downstream users are responsible for independently determining
whether their use and redistribution of this component are permitted.

## microG Services and Companion / FakeStore

- Source: <https://github.com/microg/GmsCore>
- License: Apache License 2.0
- Component versions and hashes: `app/src/main/assets/microg/NOTICE.txt`
- License text: `app/src/main/assets/licenses/microG-Apache-2.0.txt`

The APK files are bundled so a fresh container can bootstrap the Google-service
compatibility layer without downloading executable code at first launch.

## Google Material refresh icon

- Source: https://github.com/google/material-design-icons/blob/master/src/navigation/refresh/materialiconsround/24px.svg
- Copyright: Google LLC
- License: Apache License 2.0; bundled text: `app/src/main/assets/licenses/Material-Icons-Apache-2.0.txt`
- Asset: `app/src/main/res/drawable/ic_action_refresh.xml`

The original SVG path is retained and converted to Android VectorDrawable syntax.

## Zero Association project icon

- Copyright: 都市零协会 / LocalizeLimbusCompany
- Source: https://github.com/LocalizeLimbusCompany
- Original avatar: https://avatars.githubusercontent.com/u/129521269?v=4&s=128
- Asset: `app/src/main/res/drawable-nodpi/zero_association.png`

The unmodified official avatar identifies the translation source in the app.
It remains third-party artwork and is not relicensed under the root GPL license.

## Chinese localization font

- Runtime asset: `app/src/main/assets/runtime/ChineseFont.ttf`
- Source project: <https://github.com/be5invis/Sarasa-Gothic>
- Bundled by LocalizeLimbusCompany: <https://github.com/LocalizeLimbusCompany/LocalizeLimbusCompany/blob/231a8bcfc347273e7769b70ebc4f9f3e2fecaa5a/Fonts/ChineseFont.ttf>
- Font face: `Sarasa-Gothic-SC-Bold`
- SHA-256: `a56a06f1af27726bc5def015b61deecbbdf5ae6d954a91b1131d8a17290def35`
- Sarasa Gothic license: SIL Open Font License 1.1
- OFL text: `app/src/main/assets/licenses/Sarasa-Gothic-OFL-1.1.txt`

The font remains subject to the SIL Open Font License and is not relicensed under
GPL-3.0.

## Native hook and Android-derived files

ARM64 relocation, libc alias handling, and signal-context comparison also incorporate
work from [BBBEANNN/limbusZhCN PR #17](https://github.com/BBBEANNN/limbusZhCN/pull/17).
The original And64InlineHook MIT notice is retained in its source files.

The vendored runtime contains Android Open Source Project-derived files and
native hook implementations whose Apache-2.0, MIT, or other notices are kept in
their original source headers. Those headers control the corresponding files.

## Game names and artwork

Limbus Company, Project Moon, related names, characters, and artwork belong to
their respective rights holders. This is an unofficial community project and is
not endorsed by or affiliated with Project Moon. No ownership of third-party
trademarks or artwork is claimed.

## DexMaker

- Component: `com.linkedin.dexmaker:dexmaker:2.28.6`
- Source: https://github.com/linkedin/dexmaker
- License: Apache License 2.0
- Generates an in-memory implementation of the device's package-manager interface; existing container calls remain the delegate.

## Android apksig

- Component: `com.android.tools.build:apksig:8.8.0` (Android Open Source Project)
- Source: https://android.googlesource.com/platform/tools/apksig/
- License: Apache License 2.0
- Used for verifying user-selected APK signatures and reading binary Android manifests before system installation.

## AALC configuration interoperability

- Project: [KIYI671/AhabAssistantLimbusCompany](https://github.com/KIYI671/AhabAssistantLimbusCompany)
- Reference version: V1.6.2, revision `ec8aa1750f823f2c5daf76d1807282b17b968a30`
- Upstream license: AGPL-3.0
- Interface reference: `app/src/main/assets/automation/aalc-v1.6.2-schema.json`

AALC's task and strategy design informed BYBUS cruise configuration. BYBUS reads and
writes compatible configuration fields; its Android runtime is implemented in this
repository and does not bundle the AALC application. Unsupported export fields are
reported instead of claiming full format equivalence.

## Game formation-code format

- Reference: [R894/LimbusTeamCodes](https://github.com/R894/LimbusTeamCodes)
- License: MIT; text: [LimbusTeamCodes-MIT.txt](docs/licenses/LimbusTeamCodes-MIT.txt)
- Implementation: `app/src/main/java/com/example/limbuszhcn/automation/FormationCode.kt`

## SnakeYAML

- Component: `org.yaml:snakeyaml:2.4`
- Source: https://bitbucket.org/snakeyaml/snakeyaml
- License: Apache License 2.0
- Used by the bounded, safe configuration importer.

## Community catalogues

- Source: https://limbus.eldritchtools.com/
- Bundled theme and E.G.O gift catalogues retain source URLs in their metadata.
- Community formations and artwork are loaded on demand. Game names and artwork
  remain the property of their original rights holders.

## Local Mod resource adapters (1.2 development)

- Unity serialization format reference: [K0lb3/UnityPy](https://github.com/K0lb3/UnityPy),
  revision `21a3b6e90986db3ffa5e9c3a5f41f0669b9dc75f`; MIT notice:
  [UnityPy-MIT.txt](docs/licenses/UnityPy-MIT.txt).
- Resource-conversion and type-tree traversal reference:
  [Vastrilliant/ZSingularity](https://github.com/Vastrilliant/ZSingularity),
  revision `810ead01bdbdf20ecfa2c0181dba7f9e75651ef6`, GPL-3.0.
  BYBUS implements the Android path; it does not embed the iOS application or Metal shaders.
- Crunch decoder: Richard Geldreich, Jr. and Binomial LLC, Copyright 2010–2016.
  The three source headers under `Foundation/crunch` are taken unchanged from the
  ZSingularity revision above. The Zlib license is retained in their source headers.
- `.carra` / `.carra2` interface reference: [LEAGUE-OF-NINE/LimbusModLoader](https://github.com/LEAGUE-OF-NINE/LimbusModLoader),
  revision `eaae28f8065a8e8e7329bb5792f44ff4933ea40f`, GPL-3.0.
  No third-party character artwork or game resource bundles are redistributed.
