// The file fastLink.sh waits for is the one Scala.js writes, when the build chooses where to link
ThisBuild / scalaVersion := "3.10.1"
ThisBuild / fullstackJsProject := client

lazy val client = project
  .in(file("modules/client"))
  .enablePlugins(ScalaJSPlugin)
  .settings(
    name := "Web Client", // not the project's id: Scala.js names its folder after the module
    scalaJSUseMainModuleInitializer := true,
    Compile / fastLinkJS / scalaJSLinkerOutputDirectory := baseDirectory.value / "linked"
  )

lazy val root = project
  .in(file("."))
  .aggregate(client)
  .enablePlugins(FullstackPlugin)

// @transient: sbt 2 must not cache this check, it reads files on disk
@transient
lazy val checkMainJs = taskKey[Unit]("Check that MAIN_JS_PATH is what Scala.js linked")

checkMainJs := {
  val env = (ThisBuild / baseDirectory).value / "scripts-managed" / "build-env.sh"
  val path = IO.readLines(env).collectFirst { case l if l.startsWith("MAIN_JS_PATH=") =>
    l.stripPrefix("MAIN_JS_PATH=").replace("\"", "")
  }
  val linked = path.exists(p => file(p).isFile)
  if (!linked) sys.error(s"fastLink.sh would wait forever: no file at $path")
}
