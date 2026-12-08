AIM Client - build on GitHub (no PC needed)

1) github.com -> New repository -> name: AIM -> Create.
2) Add file -> Upload files -> upload EVERY file from this zip root:
   AimClient.java, AimScreen.java, Module.java, Modules.java,
   build.gradle, settings.gradle, gradle.properties, fabric.mod.json
3) Add file -> Create new file -> type the name EXACTLY:
   .github/workflows/build.yml
   Paste the content of build.yml (included in this zip) -> Commit.
4) Open the Actions tab -> "build" -> wait (3-6 min) until green.
5) Open the finished run -> Artifacts -> AIM-jar -> download -> unzip.
   File: "AIM Client.jar"
6) Install: Fabric Loader 0.19.5+ for Minecraft 26.3 + Fabric API.
   Put "AIM Client.jar" and Fabric API in the mods folder.

If the build fails: open the failed run, copy the red error lines, send them to Claude.
If it says it cannot find fabric-api: edit gradle.properties, set fabric_api_version
to the newest "+26.3" version listed on modrinth.com/mod/fabric-api.
