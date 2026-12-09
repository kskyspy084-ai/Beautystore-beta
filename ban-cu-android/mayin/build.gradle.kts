plugins { id("com.android.application") }

android {
    namespace = "com.loanphuong.mayin"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.loanphuong.mayin"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }
    buildTypes {
        // App không có dữ liệu riêng: ký bằng chữ ký debug của máy tính này
        release { signingConfig = signingConfigs.getByName("debug") }
    }
    lint { checkReleaseBuilds = false }   // dựng được cả khi không có mạng
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
