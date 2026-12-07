# Torrent runtime

Pinned Maven artifacts (downloaded by `setup.sh`, not committed):

- `org.libtorrent4j:libtorrent4j:2.1.0-39`
- `org.libtorrent4j:libtorrent4j-linux:2.1.0-39`

The Java binding is [libtorrent4j](https://github.com/aldenml/libtorrent4j), MIT licensed. It wraps [libtorrent](https://github.com/arvidn/libtorrent), BSD licensed. The pinned native runtime reports libtorrent 2.1.0.0, Boost 1.90 and OpenSSL 3.5.5.

Notices are copied into the APK under `res/licenses/`:

| Component | Notice | Upstream source |
| --- | --- | --- |
| libtorrent4j (including inherited FrostWire notice) | `libtorrent4j.txt` | https://github.com/aldenml/libtorrent4j/blob/master/LICENSE.md |
| libtorrent | `libtorrent.txt` | https://github.com/arvidn/libtorrent/blob/master/COPYING |
| Boost | `boost.txt` | https://github.com/boostorg/boost/blob/boost-1.90.0/LICENSE_1_0.txt |
| OpenSSL | `openssl.txt` | https://github.com/openssl/openssl/blob/openssl-3.5.5/LICENSE.txt |

FFmpeg remains a separately installed host program; it is not bundled in the APK.
