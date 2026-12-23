// 国内镜像在前保证 Android Studio 能同步;官方源紧随其后,
// 镜像偶发 502 时 Gradle 能换官方源继续(阿里云 public 放最后,避免它先报错拦住 guava 等依赖)
pluginManagement {
    repositories {
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
        google(); gradlePluginPortal(); mavenCentral()
        maven { url = uri("https://maven.aliyun.com/repository/public") }
    }
}
dependencyResolutionManagement {
    repositories {
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        google(); mavenCentral()
        maven { url = uri("https://maven.aliyun.com/repository/public") }
    }
}
rootProject.name = "DolceMusicTV"
include(":app")
