pluginManagement {
    repositories {
        maven("https://maven.aliyun.com/repository/google") {
            name = "AliyunGoogle"
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        maven(providers.gradleProperty("jdcrRepo").getOrElse("../JdcrDependencies/sdk-repo")) {
            content {
                includeGroupAndSubgroups("com.github.ljwx")
                includeGroup("com.github.jdcr")
            }
        }
        maven("../../../kmp/project/JdcrKmpApp/gradle/sdk-repo") {
            content {
                includeGroupAndSubgroups("com.github.ljwx")
                includeGroup("com.github.jdcr")
            }
        }
        maven("https://maven.aliyun.com/repository/google") {
            name = "AliyunGoogle"
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "JdcrFeature"
includeBuild("../JdcrWebView") {
    dependencySubstitution {
        substitute(module("com.github.jdcr:jdcrhybrid")).using(project(":jdcrhybrid"))
        substitute(module("com.github.jdcr:hybrid-compose")).using(project(":hybrid-compose"))
    }
}
include(":app", ":streamchat")
include(":toolbridge")
