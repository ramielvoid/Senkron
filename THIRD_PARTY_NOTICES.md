# Üçüncü Taraf Lisans Bildirimleri (Third-Party Notices)

Bu proje, Film & Dizi bölümündeki **VESSEL** kaynağı kapsamında aşağıdaki açık kaynak bileşenleri içerir ve/veya kullanır:

## 1. Vessel Media Engine (`vessel-ffi`, `libvessel_ffi.so`, `uniffi.vessel_ffi`)
- **Kaynak:** https://github.com/falsisdev/vessel
- **Sürüm / Commit:** `v0.8.81` (`b804dfeae914f2a825ce011c0310d9f08f17d93d`)
- **Lisans:** GNU General Public License v3.0 or later (**GPL-3.0-or-later**)
- **Dahil edilen dosyalar:**
  - `app/src/main/java/uniffi/vessel_ffi/vessel_ffi.kt` (UniFFI 0.29 ile üretilen Kotlin bağlayıcıları)
  - `app/src/main/jniLibs/arm64-v8a/libvessel_ffi.so` (`v0.8.81` resmi sürümünden çıkarılıp `llvm-strip --strip-unneeded` ile küçültülmüştür)
  - `app/src/main/jniLibs/armeabi-v7a/libvessel_ffi.so` (`v0.8.81` resmi sürümünden çıkarılıp `llvm-strip --strip-unneeded` ile küçültülmüştür)
  - `app/src/main/jniLibs/x86_64/libvessel_ffi.so` (`v0.8.81` resmi sürümünden çıkarılıp `llvm-strip --strip-unneeded` ile küçültülmüştür)
  - `app/src/main/java/dev/falsis/vessel/data/AndroidSecretBridge.kt`
  - `app/src/main/java/dev/falsis/vessel/VesselApp.kt` (JNI `nativeInitTls` köprüsü)

### GPL-3.0 Yükümlülük Notu
Vessel (`libvessel_ffi.so` ve UniFFI Kotlin bağlayıcıları) **GPL-3.0** lisanslıdır. GPL-3.0 güçlü copyleft bir lisanstır:
- Vessel motorunu uygulama ile birlikte dağıtırsanız (APK/AAB paylaşımı vb.), Vessel ile bağlantılı dağıtılan türev eserin kaynak kodunu GPL-3.0 uyumlu koşullarla erişilebilir kılmanız, telif/lisans bildirimlerini korumanız ve yapılan değişiklikleri belirtmeniz gerekir.
- Yeniden üretim adımları için `scripts/update-vessel-ffi.sh` dosyasına bakabilirsiniz.

## 2. Anthology (Vessel) Eklenti Deposu
- **Kaynak:** https://github.com/falsisdev/anthology-vessel
- **Varsayılan `repo.json`:** `https://raw.githubusercontent.com/falsisdev/anthology-vessel/main/repo.json`
- **Lisans:** GNU General Public License v3.0 (**GPL-3.0**)
- Eklentiler çalışma zamanında uzak depodan yüklenir; lisans ve telif hakları ilgili depoya ve eklenti yazarlarına aittir.

## 3. `rustls-platform-verifier` (Android AAR `0.2.0`)
- **Kaynak:** `falsisdev/vessel` içindeki `apps/android/maven/org/rustls/rustls-platform-verifier/0.2.0/rustls-platform-verifier-0.2.0.aar`
- **Proje:** https://github.com/rustls/rustls-platform-verifier
- **Lisans:** Apache-2.0 / MIT

## 4. Java Native Access (`net.java.dev.jna:jna:5.17.0@aar`)
- **Proje:** https://github.com/java-native-access/jna
- **Lisans:** Apache-2.0 OR LGPL-2.1-or-later
