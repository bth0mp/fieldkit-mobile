plugins { id("com.android.library") version "8.13.2" }

android {
    namespace = "com.bth0mp.fieldkit.cpu"
    compileSdk = 36
    ndkVersion = "27.1.12297006"
    externalNativeBuild { cmake { path = file("CMakeLists.txt"); version = "3.22.1" } }
    defaultConfig {
        minSdk = 26
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild { cmake { arguments += "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON"; targets += "fieldkit_cpu" } }
    }
}
