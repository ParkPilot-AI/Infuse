# Architecture

One Gradle module, split into packages by layer. `domain` knows nothing about Android, smbj or Media3.

```
app/src/main/java/com/parkpilot/umbra/
├── UmbraApp.kt, MainActivity.kt
├── di/                  Hilt bindings
├── domain/
│   ├── model/           SmbServer, MediaEntry
│   └── repository/      interfaces
├── data/
│   ├── smb/             SmbDataSource, ReadAheadReader, SmbSessionManager, SmbBrowser
│   ├── repository/      implementations (in memory for now)
│   └── db/              phase 2: Room entities and DAOs
├── player/              PlayerFactory; phase 3: frame rate matching, track selection
└── ui/
    ├── harness/         phase 1 test screen, to be deleted
    ├── theme/, servers/, browser/   phase 2
    └── player/          phase 3: OSD
```

## How a read reaches ExoPlayer

```
ExoPlayer ── SmbDataSource ── ReadAheadReader ──(1 to 4 parallel reads)── smbj File ── NAS
                   └───────── SmbSessionManager (one kept login per server)
```

- **Seeking.** SMB reads carry a file offset, so opening at a position works like an HTTP range request. A seek costs a file open and a size query, not a new login.
- **Throughput.** Up to four reads of up to 1 MB each are in flight, so the link isn't idle between requests.
- **Scrubbing.** Each open starts with a single 128 KB read and ramps up, because after a seek ExoPlayer often reads only an MKV header or cue index.
- **Dropped connections.** The failed connection is discarded and ExoPlayer's own retry resumes at the same byte.
- **Credentials.** URIs contain a server id, never a host or password.

## Audio and unsupported codecs

1. **Passthrough first.** ExoPlayer reads the HDMI sink's capabilities and sends AC3, E-AC3, TrueHD and DTS as bitstream when the receiver supports them. This is the only path that keeps Atmos and DTS:X.
2. **FFmpeg audio extension** for a TV or soundbar that can't take TrueHD or DTS-HD. It decodes to PCM, so object metadata is lost. Google publishes no binary: `libraries/decoder_ffmpeg` in the Media3 repository must be built with the NDK. `PlayerFactory` already uses it if present. Check FFmpeg's licence terms for the decoders you enable.
3. **LibVLC** as a last resort for formats Media3 can't open. It is a separate player with its own surface, tracks and seeking, so it needs a common player interface, and it can't use a Media3 `DataSource`. Add it only if real files need it.

## Phases

- **1 (now):** project, manifest, SMB streaming, test screen.
- **2:** Room with Keystore-encrypted credentials, server manager, folder browser, subtitle matching, artwork.
- **3:** player OSD, resume, track selector, technical badge, frame rate matching through `preferredDisplayModeId`.

Libraries for later phases (Room, Coil) are already declared.
