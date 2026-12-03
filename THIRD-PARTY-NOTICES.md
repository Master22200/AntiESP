# Third-Party Notices

AntiESP's original source code is licensed under the MIT License. See the
repository-root `LICENSE`. Third-party components listed below retain their
own licenses; the AntiESP license does not replace or relicense them.

## Create (optional external integration)

Versions referenced by the current branches:

- Minecraft 1.20.1: Create 6.0.8 (`com.simibubi.create`, optional runtime mod).
- Minecraft 1.21.1: Create 6.0.10 (`com.simibubi.create`, optional runtime mod).
- Minecraft 1.21.11: no Create integration is included in this branch.

AntiESP's production JARs do not bundle or shade Create. Create is resolved as a
development/compile dependency for integration code and is installed separately
by users who choose to run Create. The audited 1.21.1 release JAR contains no
Create classes or Create assets; source archives also contain no copied
`assets/create` tree.

Create's upstream licensing is split:

- Code outside `src/main/resources/assets/` is MIT-licensed.
- Files under `src/main/resources/assets/` are marked All Rights Reserved by
the Create project.

AntiESP does not copy or redistribute Create assets. Create source-code notice:

> MIT License
>
> Copyright (c) The Create Team / The Creators of Create
>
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

Upstream license: https://github.com/Creators-of-Create/Create/blob/mc1.21.1/dev/LICENSE.md

## Sable Companion (MIT; bundled only in the Minecraft 1.21.1 all-JAR)

- Component: `sable-companion-common-1.21.1`
- Version: `1.6.0`
- Maven group: `dev.ryanhcode.sable-companion`
- Upstream: https://github.com/ryanhcode/sable-companion
- License: MIT
- Copyright notice in the embedded library: `Copyright (c) 2026 RyanHCode`.

The AntiESP 1.21.1 `antiesp-1.0.0-all.jar` inspected for this package contains
this library as a Jar-in-Jar dependency. Its nested JAR also contains its own
`LICENSE` file. The notice is reproduced here as an additional record:

> MIT License
>
> Copyright (c) 2026 RyanHCode
>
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

## Sable mod (not bundled)

The Sable mod itself is an optional external mod and is not included in the
AntiESP source or release JARs audited here. Its upstream project declares
PolyForm Shield License 1.0.0. AntiESP does not relicense or redistribute Sable.
Users obtain Sable separately from its author:

- https://github.com/ryanhcode/sable
- https://polyformproject.org/licenses/shield/1.0.0/

## NeoForged MDK template files

The Minecraft 1.21.1 source archive contains `TEMPLATE_LICENSE.txt`, which
identifies NeoForged MDK template files under a separate MIT notice. Keep that
file in the 1.21.1 source repository. The AntiESP `LICENSE` does not replace
that template notice.
