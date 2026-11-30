# Native layout fixture

`layout.klib` is a metadata-only test library, with no SDK headers or native binaries.
It contains public `platform.test.Struct` with `CStruct.VarType(size=16, align=8)`
and an `Int` property whose getter has `CStruct.MemberAt(offset=8)`.

The fixture is generated with the OHOS guard test helpers:
`writeLayoutKlib(file, layoutModule(layoutClass()), KlibFormat.ZipArchive)`.
The helpers use `KlibWriter` and `KlibModuleMetadata.write()` from this repository.

Both original and embeddable ABI tools must preserve these original metadata
package names and render the layout attributes. This detects relocation of package
name literals, which text-only dump parsing tests cannot catch.
