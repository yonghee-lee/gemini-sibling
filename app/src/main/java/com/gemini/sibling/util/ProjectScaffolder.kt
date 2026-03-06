package com.gemini.sibling.util

import com.gemini.sibling.domain.Project
import com.gemini.sibling.domain.ProjectType
import org.json.JSONObject
import java.io.File

object ProjectScaffolder {

    fun scaffold(context: android.content.Context, project: Project) {
        val projectDir = File(project.path)
        if (!projectDir.exists()) {
            projectDir.mkdirs()
        }

        // 1. Common Scaffolding
        createFile(projectDir, "ideadoc.md", getIdeadocTemplate(project))
        createFile(projectDir, "GEMINI.md", getGeminiMdTemplate(context, project))
        createFile(projectDir, "README.md", "# ${project.name}\n\nProject created with Leda.")
        
        val geminiDir = File(projectDir, ".gemini")
        if (!geminiDir.exists()) geminiDir.mkdirs()
        createFile(geminiDir, "settings.json", getSettingsJson(project))
        
        // Artifacts dir
        val artifactsDir = File(projectDir, "artifacts")
        artifactsDir.mkdirs()
        File(artifactsDir, "tmp").mkdirs()
        File(artifactsDir, "classes").mkdirs()

        // 2. Type-Specific Scaffolding
        when (project.projectType) {
            ProjectType.ANDROID_APP -> scaffoldAndroid(context, projectDir, project)
            ProjectType.NODEJS_APP -> scaffoldNodeJs(projectDir, project)
            ProjectType.PYTHON_FASTAPI -> scaffoldPythonFastApi(projectDir, project)
        }
    }
    
    private fun scaffoldAndroid(context: android.content.Context, dir: File, project: Project) {
        createFile(dir, "build.gradle", getRootBuildGradle())
        createFile(dir, "settings.gradle", "rootProject.name = \"${project.name}\"\ninclude ':app'")
        
        val wrapperDir = File(dir, "gradle/wrapper")
        wrapperDir.mkdirs()
        createFile(wrapperDir, "gradle-wrapper.properties", getGradleWrapperProperties())
        
        val runtimeJar = File(context.filesDir, "runtime/gradle-wrapper.jar")
        val targetJar = File(wrapperDir, "gradle-wrapper.jar")
        if (runtimeJar.exists()) runtimeJar.copyTo(targetJar, overwrite = true)
        
        createFile(dir, "gradlew", getGradlewScript())
        File(dir, "gradlew").setExecutable(true)
        createFile(dir, "gradlew.bat", "@rem Gradle Wrapper Script")

        createFile(dir, "gradle.properties", getGradleProperties(dir, context))
        createFile(dir, "build_manual.sh", getManualBuildScript(context, project))
        File(dir, "build_manual.sh").setExecutable(true)

        val appDir = File(dir, "app")
        appDir.mkdirs()
        createFile(appDir, "build.gradle", getAppBuildGradle(project))
        createFile(appDir, "proguard-rules.pro", "# Proguard\n")

        val mainDir = File(appDir, "src/main")
        val javaBaseDir = File(mainDir, "java/com/example/${project.name.lowercase()}")
        val resDir = File(mainDir, "res")
        javaBaseDir.mkdirs()
        File(resDir, "layout").mkdirs()
        File(resDir, "values").mkdirs()
        File(resDir, "drawable").mkdirs()

        createFile(mainDir, "AndroidManifest.xml", getAndroidManifest(project))
        createFile(javaBaseDir, "MainActivity.java", getMainActivityJava(project))

        createFile(File(resDir, "layout"), "activity_main.xml", getActivityMainXml())
        createFile(File(resDir, "values"), "strings.xml", "<resources><string name=\"app_name\">${project.name}</string></resources>")
        createFile(File(resDir, "values"), "colors.xml", getColorsXml())
        createFile(File(resDir, "values"), "themes.xml", getThemesXml())

        createFile(dir, "aapt2_wrapper.sh", getAapt2WrapperScript(context))
        File(dir, "aapt2_wrapper.sh").setExecutable(true)
    }

    private fun scaffoldNodeJs(dir: File, project: Project) {
        createFile(dir, "package.json", "{\n  \"name\": \"${project.name.lowercase()}\",\n  \"version\": \"1.0.0\",\n  \"main\": \"index.js\"\n}")
        createFile(dir, "index.js", "console.log(\"Hello from ${project.name}\");")
    }

    private fun scaffoldPythonFastApi(dir: File, project: Project) {
        val mainPy = """
            from fastapi import FastAPI
            from pydantic import BaseModel

            app = FastAPI(title="${project.name}")

            class Item(BaseModel):
                name: str
                description: str | None = None

            @app.get("/")
            async def read_root():
                return {"message": "Hello from ${project.name}!"}

            @app.post("/items/")
            async def create_item(item: Item):
                return {"item_name": item.name, "description": item.description}
        """.trimIndent()

        createFile(dir, "main.py", mainPy)
        createFile(dir, "requirements.txt", "fastapi\nuvicorn\n")
        
        // Optional startup script for convenience
        createFile(dir, "run.sh", "#!/bin/sh\npython -m uvicorn main:app --host 0.0.0.0 --port 8000 --reload\n")
        File(dir, "run.sh").setExecutable(true)
    }

    private fun createFile(parent: File, name: String, content: String) {
        val file = File(parent, name)
        if (!file.exists()) file.writeText(content)
    }

    private fun getIdeadocTemplate(project: Project): String = "# Project: ${project.name}\n\nFeatures go here."

    private fun getGeminiMdTemplate(context: android.content.Context, project: Project): String {
        val runtimeDir = File(context.filesDir, "runtime")
        val jdkBin = File(runtimeDir, "jdk/bin").absolutePath
        val sdkDir = File(runtimeDir, "sdk").absolutePath
        val binDir = File(sdkDir, "build-tools/34.0.0").absolutePath
        val libDir = File(binDir, "lib").absolutePath
        val frameworkDir = File(sdkDir, "platforms/android-25").absolutePath
        
        return """
            # 🚀 Leda Command Center: ${project.name}
            
            Environment: **Android 7.1.1 (API 25)**.
            
            ## 📋 Guaranteed Paths
            - **JDK**: $jdkBin
            - **SDK Tools**: $binDir (aapt2, d8.jar, apksigner.jar)
            - **android.jar**: $frameworkDir/android.jar
            
            ## 🛠 1. Setup Environment
            ```bash
            export JAVA_HOME=$runtimeDir/jdk
            export ANDROID_HOME=$sdkDir
            export LD_LIBRARY_PATH=$binDir/lib:$runtimeDir/jdk/lib:${'$'}LD_LIBRARY_PATH
            export PATH=$jdkBin:$binDir:${'$'}PATH
            export ANDROID_JAR=$frameworkDir/android.jar
            ```
            
            ## 🏗 2. Direct Build Pipeline (Success Strategy)
            Always use `./build_manual.sh` which uses the most compatible way:
            - Uses `java -jar` for d8 and apksigner to avoid shell script errors.
            - Uses JDK's `jar` tool instead of `zip`.
            - Generates Keystore automatically.
            
            ## ✅ FIXED in this version:
            - **Package Name**: Added to AndroidManifest.xml.
            - **Library Path**: Includes JDK libs.
            - **DEXing**: Pre-zips classes into JAR for stability.
            - **Path**: Uses build-tools 34.0.0.
        """.trimIndent()
    }

    private fun getManualBuildScript(context: android.content.Context, project: Project): String {
        val runtimeDir = File(context.filesDir, "runtime")
        val jdkBin = File(runtimeDir, "jdk/bin").absolutePath
        val sdkDir = File(runtimeDir, "sdk").absolutePath
        val binDir = File(sdkDir, "build-tools/34.0.0").absolutePath
        val libDir = File(binDir, "lib").absolutePath
        val frameworkDir = File(sdkDir, "platforms/android-25").absolutePath
        
        return """
            #!/system/bin/sh
            # Leda Direct Build Pipeline (STRICT / SURVIVAL MODE)
            
            export JAVA_HOME=$runtimeDir/jdk
            export ANDROID_HOME=$sdkDir
            export LD_LIBRARY_PATH=$libDir:$runtimeDir/jdk/lib:${'$'}LD_LIBRARY_PATH
            export PATH=$jdkBin:$binDir:${'$'}PATH
            
            # Copy android.jar locally to avoid path/permission issues
            cp $frameworkDir/android.jar ./android.jar
            export ANDROID_JAR=$(pwd)/android.jar
            
            # Ensure directories exist and are clean
            mkdir -p artifacts/classes
            rm -rf artifacts/*
            mkdir -p artifacts/classes
            
            echo "--- 1. Keystore Check ---"
            if [ ! -f .gemini/debug.keystore ]; then
                mkdir -p .gemini
                keytool -genkey -v -keystore .gemini/debug.keystore -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android,O=Leda,C=US" -storepass android -keypass android
            fi
            KS_PATH=$(pwd)/.gemini/debug.keystore
            
            echo "--- 2. Resource Compilation (aapt2) ---"
            aapt2 compile --dir app/src/main/res -o artifacts/res.zip
            aapt2 link --manifest app/src/main/AndroidManifest.xml -I ${'$'}ANDROID_JAR -o artifacts/app-unsigned.apk artifacts/res.zip --java app/src/main/java
            
            echo "--- 3. Java Compilation (javac) ---"
            find app/src/main/java -name "*.java" > artifacts/sources.txt
            javac -source 1.8 -target 1.8 -bootclasspath ${'$'}ANDROID_JAR -d artifacts/classes @artifacts/sources.txt
            
            echo "--- 4. Dexing (d8 jar) ---"
            # Zip classes first to avoid d8 directory issues
            cd artifacts/classes && jar cf ../classes.jar . && cd ../..
            java -Xmx512m -cp $libDir/d8.jar com.android.tools.r8.D8 --lib ${'$'}ANDROID_JAR --output artifacts/ artifacts/classes.jar
            
            echo "--- 5. Packaging (jar tool) ---"
            cp artifacts/app-unsigned.apk artifacts/app-final.apk
            cd artifacts && jar -uf app-final.apk classes.dex && cd ..
            
            echo "--- 6. Signing (apksigner jar) ---"
            java -jar $libDir/apksigner.jar sign --ks "${'$'}KS_PATH" --ks-pass pass:android --out artifacts/app-signed.apk artifacts/app-final.apk
            
            mkdir -p /sdcard/Leda
            cp artifacts/app-signed.apk /sdcard/Leda/${project.name}.apk
            echo "Done! Final APK: /sdcard/Leda/${project.name}.apk"
        """.trimIndent()
    }

    private fun getGradleProperties(projectDir: File, context: android.content.Context): String {
        val runtimeDir = File(context.filesDir, "runtime")
        val aapt2Path = File(runtimeDir, "sdk/build-tools/34.0.0/aapt2").absolutePath
        val tmpDir = File(projectDir, "artifacts/tmp").absolutePath
        return "org.gradle.jvmargs=-Xmx1024m -Xss4m -Djava.io.tmpdir=$tmpDir\nandroid.useAndroidX=false\nandroid.enableJetifier=false\nandroid.aapt2FromMavenOverride=$aapt2Path\n"
    }

    private fun getGradlewScript(): String = """
#!/system/bin/sh
APP_HOME=$(cd "$(dirname "$0")" > /dev/null && pwd -P)
CLASSPATH=${'$'}APP_HOME/gradle/wrapper/gradle-wrapper.jar
DEFAULT_JVM_OPTS="-Dfile.encoding=UTF-8 -Xmx128m"
[ -n "${'$'}JAVA_HOME" ] && JAVACMD="${'$'}JAVA_HOME/bin/java" || JAVACMD="java"
exec "${'$'}JAVACMD" ${'$'}DEFAULT_JVM_OPTS -classpath "${'$'}CLASSPATH" org.gradle.wrapper.GradleWrapperMain "${'$'}@"
    """.trimIndent()

    private fun getRootBuildGradle(): String = "buildscript { repositories { google(); mavenCentral() }; dependencies { classpath \"com.android.tools.build:gradle:7.4.2\" } }\nallprojects { repositories { google(); mavenCentral() } }\n"

    private fun getAppBuildGradle(project: Project): String = """
        plugins { id 'com.android.application' }
        android {
            namespace 'com.example.${project.name.lowercase()}'
            compileSdk 25
            buildToolsVersion "25.0.0"
            defaultConfig {
                applicationId "com.example.${project.name.lowercase()}"
                minSdk 21
                targetSdk 25
                versionCode 1
                versionName "1.0"
            }
            compileOptions { sourceCompatibility JavaVersion.VERSION_1_8; targetCompatibility JavaVersion.VERSION_1_8 }
        }
        dependencies { implementation 'com.android.support:support-v4:25.4.0' }
    """.trimIndent()

    private fun getMainActivityJava(project: Project): String = """
        package com.example.${project.name.lowercase()};
        import android.app.Activity;
        import android.os.Bundle;
        public class MainActivity extends Activity {
            @Override
            protected void onCreate(Bundle savedInstanceState) {
                super.onCreate(savedInstanceState);
                setContentView(android.R.layout.simple_list_item_1);
            }
        }
    """.trimIndent()

    private fun getAndroidManifest(project: Project): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.example.${project.name.lowercase()}">
            <application android:allowBackup="true" android:label="${project.name}" android:supportsRtl="true" android:theme="@android:style/Theme.DeviceDefault.Light.DarkActionBar">
                <activity android:name=".MainActivity" android:exported="true">
                    <intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter>
                </activity>
            </application>
        </manifest>
    """.trimIndent()

    private fun getActivityMainXml(): String = "<?xml version=\"1.0\" encoding=\"utf-8\"?><RelativeLayout xmlns:android=\"http://schemas.android.com/apk/res/android\" android:layout_width=\"match_parent\" android:layout_height=\"match_parent\"><TextView android:layout_width=\"wrap_content\" android:layout_height=\"wrap_content\" android:text=\"Leda Native Build Success!\" android:layout_centerInParent=\"true\" /></RelativeLayout>"
    private fun getColorsXml(): String = "<resources><color name=\"black\">#000000</color><color name=\"white\">#FFFFFF</color></resources>"
    private fun getThemesXml(): String = "<resources><style name=\"Theme.MyApplication\" parent=\"android:Theme.DeviceDefault.Light.DarkActionBar\" /></resources>"
    private fun getGradleWrapperProperties(): String = "distributionUrl=https\\://services.gradle.org/distributions/gradle-7.5.1-bin.zip\n"

    private fun getSettingsJson(project: Project): String = JSONObject().apply {
        put("projectType", project.projectType.name)
        put("context_window", 1000000)
        put("created_at", System.currentTimeMillis())
        put("tools", JSONObject().apply {
            put("approvalMode", "auto_edit")
            put("shell", JSONObject().apply { put("enableInteractiveShell", true) })
        })
    }.toString(4)

    private fun getAapt2WrapperScript(context: android.content.Context): String {
        val runtimeDir = File(context.filesDir, "runtime")
        val buildToolsLib = File(runtimeDir, "sdk/build-tools/leda/lib").absolutePath
        val aapt2Path = File(runtimeDir, "sdk/build-tools/leda/aapt2").absolutePath
        return "#!/system/bin/sh\nexport LD_LIBRARY_PATH=$buildToolsLib:\$LD_LIBRARY_PATH\nexec $aapt2Path \"$@\"\n"
    }
}
