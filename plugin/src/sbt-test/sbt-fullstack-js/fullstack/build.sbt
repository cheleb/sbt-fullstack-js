import dev.cheleb.sbt.fullstackjs.PackageManager

ThisBuild / scalaVersion := "3.10.1"
ThisBuild / fullstackJsPackageManager := PackageManager.Npm
ThisBuild / fullstackJsProject := client
ThisBuild / fullstackJvmProject := Some(server)
ThisBuild / fullstackScriptsTemplates ~= (_ + ("hello.sh" -> "echo {{appProjectId}} {{serverProjectId}}"))

lazy val client = project.in(file("modules/client"))
lazy val server = project.in(file("modules/server"))

lazy val root = project
  .in(file("."))
  .aggregate(client, server)
  .enablePlugins(FullstackPlugin)

// @transient: sbt 2 must not cache this check, it reads files on disk
@transient
lazy val checkScripts = taskKey[Unit]("Check the generated scripts")

checkScripts := {
  val dir = (ThisBuild / baseDirectory).value / "scripts-managed"
  def read(name: String): String = IO.read(dir / name)
  def assertContains(name: String, expected: String): Unit = {
    val content = read(name)
    if (!content.contains(expected))
      sys.error(s"$name does not contain [$expected]:\n$content")
  }
  def assertNotContains(name: String, unexpected: String): Unit = {
    val content = read(name)
    if (content.contains(unexpected))
      sys.error(s"$name should not contain [$unexpected]:\n$content")
  }

  val scripts = Seq(
    "setup.sc",
    "fastLink.sh",
    "npmDev.sh",
    "ci-build.sh",
    "dockerPublish.sh",
    "dockerPublishLocal.sh",
    "fullstackRun.sh",
    "serverRun.sh",
    "hello.sh"
  )

  scripts.foreach { name =>
    val file = dir / name
    if (!file.exists()) sys.error(s"Missing script $name")
    if (!file.canExecute()) sys.error(s"$name is not executable")
    val lines = IO.readLines(file)
    val comment = if (name.endsWith(".sc")) "//" else "#"
    val expectedHeader =
      comment + "-- DO NOT EDIT: This file is managed by sbt-fullstack-js plugin --"
    if (lines.lift(1) != Some(expectedHeader))
      sys.error(s"$name has no managed header on line 2: ${lines.take(2)}")
    assertNotContains(name, "{{")
  }

  // Whole-line match: a substring check would accept "modules/client-broken"
  def assertLine(name: String, expected: String): Unit = {
    val lines = IO.readLines(dir / name).map(_.trim)
    if (!lines.contains(expected))
      sys.error(s"$name has no line [$expected]:\n${lines.mkString("\n")}")
  }

  assertContains("setup.sc", "scala-cli")
  assertLine("setup.sc", "val app = args.headOption.getOrElse(\"client\")")
  assertContains("setup.sc", "client / \"package-lock.json\"")
  assertLine("setup.sc", "os.proc(\"npm\", command).call(cwd = client)")
  assertLine("fastLink.sh", "sbt --batch -Dsbt.supershell=false '~client/fastLinkJS'")
  assertLine("npmDev.sh", "cd modules/client")
  assertLine("npmDev.sh", "npm run dev")
  assertLine("ci-build.sh", "sbt -mem 4096 \"server/compile\"")
  assertLine("ci-build.sh", "cd modules/client")
  assertLine("ci-build.sh", "npm run build")
  assertLine("dockerPublish.sh", "sbt -mem 4096 \"project server; set fullstackNpmBuild := true; Docker/publish\"")
  assertLine("dockerPublishLocal.sh", "sbt -mem 4096 \"project server; set fullstackNpmBuild := true; Docker/publishLocal\"")
  assertLine("fullstackRun.sh", "sbt -mem 4096 \"project server; set fullstackNpmBuild := true; run\"")
  assertLine("serverRun.sh", "sbt 'fullstackServer; ~server/reStart'")
  assertLine("hello.sh", "echo client server")

  assertLine("build-env.sh", "SCALA_VERSION=3.7.4")
  assertContains("build-env.sh", "/modules/client/target/")
  assertContains("build-env.sh", "/client-fastopt/main.js\"")
  assertContains("build-env.sh", "/target/npm-dev-server-running.marker\"")
  assertContains("build-env.sh", "/target/dev-server-running.marker\"")
}
