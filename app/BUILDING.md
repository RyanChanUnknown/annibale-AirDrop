# Build notes (merged LSPosed module v0.4.8)

Toolchain used:
- JDK 17
- Android build-tools 36.0.0 (`aapt2`, `d8`, `zipalign`, `apksigner`)
- Android platform android-36 (`android.jar`)
- libxposed API 102.0.0 (`io.github.libxposed:api:102.0.0`, use `classes.jar` from the AAR)
- MiAirDrop 1.1.0 (source tag 2026.12.06.1): `classes.dex` and `lib/arm64-v8a/libdexkit.so`
- Signing: use your own JKS. **No signing key or password is included in this repository; never commit a keystore or its passwords.** The public APK is signed with the same certificate as earlier `org.annibale.xoscompat` releases so it can upgrade them in place — keep using that key for upgrades.

Commands (run from `app/`):

```powershell
aapt2 compile --dir res -o build/res.zip
aapt2 link -I <sdk>/platforms/android-36/android.jar --manifest AndroidManifest.xml --java build/gen -o build/base.apk build/res.zip
javac --release 8 -encoding UTF-8 -cp "<android.jar>;<libxposed-api-102.0.0.jar>" -d build/classes (Get-ChildItem build/gen -Recurse -Filter *.java).FullName (Get-ChildItem src -Recurse -Filter *.java).FullName
jar cf build/classes.jar -C build/classes .
d8.bat --lib "<android.jar>" --classpath "<libxposed-api-102.0.0.jar>" --min-api 33 --output build/dex build/classes.jar
python package_merged.py build/base.apk build/unsigned.apk build/dex/classes.dex <miairdrop>/classes.dex <miairdrop>/lib/arm64-v8a/libdexkit.so meta <annibale>/LICENSE <miairdrop>/LICENSE
zipalign.exe -p -f 4 build/unsigned.apk build/aligned.apk
apksigner.bat sign --ks <keystore.jks> --ks-pass pass:<storepass> --key-pass pass:<keypass> --ks-key-alias <alias> --out K90-AirDrop-merged-v0.4.8.apk build/aligned.apk
apksigner.bat verify --verbose --print-certs K90-AirDrop-merged-v0.4.8.apk
```

`<annibale>` and `<miairdrop>` are checkouts of the two upstream sources named in
[`../NOTICE.md`](../NOTICE.md); the MiAirDrop dex/binary are taken unmodified from upstream.

The APK uses the modern LSPosed module format; `META-INF/xposed/java_init.list` declares both entry classes. `classes.dex` is this module's code; `classes2.dex` is the original MiAirDrop dex.
