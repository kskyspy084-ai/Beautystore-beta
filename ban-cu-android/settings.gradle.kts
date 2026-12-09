pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "BeautyStore"
include(":app")
// App dành cho khách hàng (cài riêng, cùng máy chủ Supabase)
include(":customer")
// App phụ cho web quản lý: nhận hóa đơn từ web rồi gửi tới máy in nhiệt qua Wi-Fi / LAN
include(":mayin")
