# Third-Party Notices

debank is not affiliated with, endorsed by, or sponsored by T-Bank (АО «Т-Банк»).
No T-Bank trademarks, logos, or application assets are included in this repository.

## Protocol references

The protocol documentation, test vectors, and scrubbed fixtures were informed by
these open-source projects. No source code from them is vendored in this
repository; golden fixtures contain synthetic identifiers and scrubbed payloads.

| Project | License |
|---|---|
| [`anijackich/tbank-api`](https://github.com/anijackich/tbank-api) | MIT |
| [`icyberdeveloper/tbank-mcp`](https://github.com/icyberdeveloper/tbank-mcp) | MIT |
| [`nikitaxru/tbank-mobile-api`](https://github.com/nikitaxru/tbank-mobile-api) | MIT |
| [`bratushkadan/tbank-mobile`](https://github.com/bratushkadan/tbank-mobile) | MIT |
| [`jfk9w-go/tbank-api`](https://github.com/jfk9w-go/tbank-api) | MIT |

MIT License (applies to the reference works above; copyright notices and full
license texts are retained in the linked upstream repositories):

> Permission is hereby granted, free of charge, to any person obtaining a copy
> of this software and associated documentation files (the "Software"), to deal
> in the Software without restriction, including without limitation the rights
> to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
> copies of the Software, and to permit persons to whom the Software is
> furnished to do so, subject to the following conditions:
>
> The above copyright notice and this permission notice shall be included in all
> copies or substantial portions of the Software.
>
> THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
> IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
> FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
> AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
> LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
> OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
> SOFTWARE.

## Certificates

`core/src/main/resources/certs/` and `app/src/main/res/raw/` contain the public
Russian Trusted Root CA and Sub CA certificates distributed by the Russian
Ministry of Digital Development (`gu-st.ru`). They are public trust anchors, not
private keys.

## Runtime and build dependencies

Dependencies are listed in [`gradle/libs.versions.toml`](gradle/libs.versions.toml)
and audited in [`README.md`](README.md). They include AndroidX /
Jetpack Compose / Room / DataStore / Lifecycle / Biometric / CameraX (Apache-2.0),
OkHttp (Apache-2.0), kotlinx.serialization and kotlinx.coroutines (Apache-2.0),
ZXing core (Apache-2.0), and test-only JUnit (EPL-1.0), Truth (Apache-2.0), and
Robolectric (MIT). The in-app "Лицензии и уведомления" screen (Settings → About)
contains the license notices for runtime components.
