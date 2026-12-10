// No server project and the default package manager (bun)
ThisBuild / scalaVersion := "3.10.1"
ThisBuild / fullstackJsProject := webapp

lazy val webapp = project.in(file("modules/webapp"))

lazy val root = project
  .in(file("."))
  .aggregate(webapp)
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

  val generated = Option(dir.list()).map(_.toSet).getOrElse(Set.empty[String])
  val expected = Set("setup.sc", "fastLink.sh", "npmDev.sh", "build-env.sh")
  if (generated != expected)
    sys.error(s"Expected exactly $expected in scripts-managed, found $generated")

  (expected - "build-env.sh").foreach { name =>
    if (!(dir / name).canExecute()) sys.error(s"$name is not executable")
    assertNotContains(name, "{{")
  }

  // Whole-line match: a substring check would accept "modules/webapp-broken"
  def assertLine(name: String, expected: String): Unit = {
    val lines = IO.readLines(dir / name).map(_.trim)
    if (!lines.contains(expected))
      sys.error(s"$name has no line [$expected]:\n${lines.mkString("\n")}")
  }

  assertLine("setup.sc", "val app = args.headOption.getOrElse(\"webapp\")")
  assertContains("setup.sc", "client / \"bun.lock\"")
  assertLine("setup.sc", "os.proc(\"bun\", command).call(cwd = client)")
  assertLine("fastLink.sh", "sbt --batch -Dsbt.supershell=false '~webapp/fastLinkJS'")
  assertLine("npmDev.sh", "cd modules/webapp")
  assertLine("npmDev.sh", "bun run dev")

  assertContains("build-env.sh", "/modules/webapp/target/")
  assertContains("build-env.sh", "/webapp-fastopt/main.js\"")
  assertNotContains("build-env.sh", "SERVER_DEV_PATH")
}
