package dev.cheleb.sbt.fullstackjs

import sbt._
import sbt.Keys._
import sbt.plugins.JvmPlugin

sealed trait PackageManager {
  def bin: String
}
object PackageManager {
  case object Npm extends PackageManager {
    override def bin: String = "npm"
  }
  case object Bun extends PackageManager {
    override def bin: String = "bun"
  }
}

object FullstackPlugin extends AutoPlugin {

  override def trigger: PluginTrigger = noTrigger
  override def requires: JvmPlugin.type = JvmPlugin

  object autoImport {
    val fullstackPublicFolder = settingKey[String](
      "public folder"
    )
    // @transient: sbt 2 caches tasks, and would skip those that write files outside of its cache
    @transient
    val fullstackInit = taskKey[Unit]("init")
    @transient
    val fullstackSetup = taskKey[Unit]("setup")
    @transient
    val fullstackServer = taskKey[Unit]("server")
    val fullstackDocker: SettingKey[Boolean] =
      settingKey[Boolean]("Docker")
    val fullstackNpmBuild: SettingKey[Boolean] =
      settingKey[Boolean]("npm build (false)")
    val fullstackJsPackageManager: SettingKey[PackageManager] =
      settingKey[PackageManager]("Js package manager (npm, bun)")
        .withRank(KeyRanks.Invisible)
    val fullstackJsModules: SettingKey[String] =
      settingKey[String]("Client project module folder")
        .withRank(KeyRanks.Invisible)
    val fullstackJsAssets: SettingKey[Seq[String]] =
      settingKey[Seq[String]]("Client project asset folders")
        .withRank(KeyRanks.Invisible)
    val fullstackJsProject: SettingKey[Project] =
      settingKey[Project]("Client projects")
        .withRank(KeyRanks.Invisible)
    val fullstackJvmProject: SettingKey[Option[Project]] =
      settingKey[Option[Project]]("Server projects")
        .withRank(KeyRanks.Invisible)
    @transient
    val fullstackScripts =
      taskKey[Unit]("Generate helper scripts for fullstack development")
    val fullstackScriptsTemplates =
      settingKey[Map[String, String]]("Custom templates for fullstack scripts")
    @transient
    val fullstackScriptsVariables =
      taskKey[Map[String, String]](
        "Variables to substitute in fullstack script templates"
      )
  }

  import autoImport._

  override lazy val projectSettings = Seq(
    fullstackPublicFolder := "public",
    fullstackJsAssets := Seq(),
    fullstackNpmBuild := false
  ) ++ npmBuild

  /** Generate static files from JS project
    *
    *   - ScalaJS
    *   - copy static resources
    *     - img
    *     - css
    *
    * @return
    */
  private def npmBuild =
    Seq(
      (Compile / resourceGenerators) ++= (fullstackNpmBuild.value match {
        case true =>
          Seq(
            Def
              .taskDyn[Seq[File]] {

                val rootFolder =
                  (Compile / resourceManaged).value / fullstackPublicFolder.value
                rootFolder.mkdirs()

                Def.task {

                  streams.value.log
                    .info(
                      s"Generating static files in <${projectID.value.name}>/${rootFolder.relativeTo(baseDirectory.value).getOrElse(rootFolder)}"
                    )
                  if (
                    scala.sys.process
                      .Process(
                        List(
                          fullstackJsPackageManager.value.bin,
                          "run",
                          "build",
                          "--",
                          "--emptyOutDir",
                          "--outDir",
                          rootFolder.getAbsolutePath
                        ),
                        fullstackJsProject.value.base
                      )
                      .! == 0
                  ) {
                    copyResources(
                      fullstackJsProject.value.base,
                      rootFolder,
                      fullstackJsAssets.value
                    )
                    (rootFolder ** "*.*").get()
                  } else {
                    throw new IllegalStateException("Vite build failed")
                  }

                }

              }
              .taskValue
          )
        case false => Seq.empty
      })
    )
  private def copyResources(from: File, to: File, folders: Seq[String]) =
    folders.foreach { folder =>
      IO.copyDirectory(
        from / folder,
        to / folder,
        overwrite = true,
        preserveLastModified = true
      )
    }

  private def jsPackageManagerLockFile(
      jsPackageManager: PackageManager
  ): String =
    jsPackageManager match {
      case PackageManager.Npm => "package-lock.json"
      case PackageManager.Bun => "bun.lock"
    }

  /** Where the client is linked: its Compile / fastLinkJS /
    * scalaJSLinkerOutputDirectory, which a build can override.
    *
    * Found by name, as this plugin does not depend on sbt-scalajs. Without
    * ScalaJSPlugin on the client, falls back to the default of Scala.js.
    */
  private def fastLinkFolder(build: Extracted, clientId: String): File = {
    val client = LocalProject(clientId)
    val outputDirectory = AttributeKey[File]("scalaJSLinkerOutputDirectory")
    def isFastLink(scope: Scope): Boolean =
      (scope.project, scope.config, scope.task) match {
        case (Select(ProjectRef(_, id)), Select(config), Select(task)) =>
          id == clientId && config.name == Compile.name && task.label == "fastLinkJS"
        case _ => false
      }
    build.structure.settings
      .map(_.key)
      .find(k =>
        k.key.label == "scalaJSLinkerOutputDirectory" && isFastLink(k.scope)
      )
      .flatMap(k => build.getOpt(Scoped.scopedSetting(k.scope, outputDirectory)))
      .getOrElse(
        build.get(client / crossTarget) /
          s"${build.get(client / moduleName)}-fastopt"
      )
  }

  override lazy val buildSettings = Seq(
    fullstackJsPackageManager := PackageManager.Bun,
    fullstackJsModules := "modules",
    fullstackJvmProject := None,
    fullstackSetup := OnLoad.setup(
      (thisProject / fullstackJsProject / scalaVersion).value,
      (ThisBuild / baseDirectory).value,
      fastLinkFolder(
        Project.extract(state.value),
        (thisProject / fullstackJsProject).value.id
      ),
      (thisProject / fullstackJvmProject).value
    ),
    fullstackServer := OnLoad.server((ThisBuild / baseDirectory).value),
    fullstackScriptsTemplates := DefaultTemplates.templates(
      (thisProject / fullstackJvmProject).value
    ),
    fullstackScriptsVariables := {
      Map(
        "jsPackageManager" -> fullstackJsPackageManager.value.bin,
        "jsPackageManagerLockFile" -> jsPackageManagerLockFile(
          fullstackJsPackageManager.value
        ),
        "modules" -> fullstackJsModules.value,
        "appProjectId" -> fullstackJsProject.value.id,
        "appProjectFolder" -> fullstackJsProject.value.base.getName
      ) ++ fullstackJvmProject.value.map(p => "serverProjectId" -> p.id)
    },
    fullstackScripts := {
      val log = streams.value.log
      val base = (ThisBuild / baseDirectory).value
      val scriptsDir = base / "scripts-managed"
      val templates = fullstackScriptsTemplates.value
      val variables = fullstackScriptsVariables.value

      templates.foreach { case (name, template) =>
        val targetFile = scriptsDir / name
        if (ScriptManager.isManaged(targetFile)) {
          val content =
            ScriptManager.substitute(
              template,
              variables + ("managed" -> "scripts-managed")
            )
          ScriptManager.writeScript(scriptsDir, name, content, log)
        } else {
          log.warn(s"Skipped $name (unmanaged or custom)")
        }
      }
    },
    fullstackInit := Def.sequential(fullstackSetup, fullstackScripts).value
  )

  override lazy val globalSettings = Seq()
}
