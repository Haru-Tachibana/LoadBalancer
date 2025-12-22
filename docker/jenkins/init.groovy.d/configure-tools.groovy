import jenkins.model.*
import hudson.model.*
import hudson.tools.*
import java.util.logging.Logger

def logger = Logger.getLogger("")

// Wait for Jenkins to be ready
def instance = Jenkins.getInstance()

// Wait for tool installation plugins to be loaded
def maxWait = 30
def waited = 0
while (waited < maxWait) {
    def mavenPlugin = instance.pluginManager.getPlugin('maven-plugin')
    if (mavenPlugin != null && mavenPlugin.isActive()) {
        break
    }
    Thread.sleep(1000)
    waited++
    logger.info("Waiting for Maven plugin to load... (${waited}s)")
}
Thread.sleep(2000)

logger.info("Configuring Maven and JDK tools...")

// Configure Maven
try {
    def mavenDescriptor = instance.getDescriptor("hudson.tasks.Maven")
    if (mavenDescriptor != null) {
        def mavenInstallations = mavenDescriptor.getInstallations()
        def mavenExists = mavenInstallations.any { it.name == "Maven-3.9" }
        
        if (!mavenExists) {
            // Try to find Maven in common locations
            def mavenHome = null
            def possiblePaths = [
                "/usr/share/maven",
                "/opt/maven",
                "/usr/local/maven",
                "/usr/bin/mvn"  // If mvn is in PATH, we'll use the directory
            ]
            
            // Check if mvn is in PATH
            def mvnPath = System.getenv("PATH")?.split(":")?.find { path ->
                new File("${path}/mvn").exists()
            }
            if (mvnPath) {
                mavenHome = mvnPath
            } else {
                // Try to find from which mvn
                def proc = "which mvn".execute()
                proc.waitFor()
                if (proc.exitValue() == 0) {
                    def mvnFullPath = proc.text.trim()
                    mavenHome = new File(mvnFullPath).parent
                } else {
                    // Try common paths
                    possiblePaths.each { path ->
                        if (new File(path).exists() || new File("${path}/bin/mvn").exists()) {
                            mavenHome = path
                            return true
                        }
                    }
                }
            }
            
            if (mavenHome == null) {
                // Maven not found - configure auto-installer
                logger.info("Maven not found in system, configuring auto-installer for Maven-3.9")
                mavenHome = null  // Will trigger auto-install
            }
            
            logger.info("Configuring Maven-3.9 at: ${mavenHome ?: 'AUTO-INSTALL'}")
            
            // Create Maven installation using reflection
            def MavenInstallationClass = Class.forName("hudson.tasks.Maven\$MavenInstallation")
            def mavenInstallation
            
            if (mavenHome == null) {
                // Configure auto-installer for Maven 3.9.9
                try {
                    def InstallSourcePropertyClass = Class.forName("hudson.tools.InstallSourceProperty")
                    def MavenInstallerClass = Class.forName("hudson.plugins.maven.MavenInstaller")
                    def installer = MavenInstallerClass.newInstance("3.9.9")
                    def installSourceProperty = InstallSourcePropertyClass.newInstance([installer])
                    mavenInstallation = MavenInstallationClass.newInstance("Maven-3.9", null, [installSourceProperty])
                    logger.info("Maven-3.9 configured with auto-installer")
                } catch (Exception e) {
                    logger.warning("Auto-installer not available, using default path: ${e.message}")
                    mavenHome = "/usr/share/maven"  // Fallback
                    mavenInstallation = MavenInstallationClass.newInstance("Maven-3.9", mavenHome, [])
                }
            } else {
                mavenInstallation = MavenInstallationClass.newInstance("Maven-3.9", mavenHome, [])
            }
            
            def newInstallations = mavenInstallations.toList()
            newInstallations.add(mavenInstallation)
            // Create array using Java reflection - need to use Class.forName for array type
            def arrayClass = Class.forName("[L${MavenInstallationClass.name};")
            def arrayType = java.lang.reflect.Array.newInstance(MavenInstallationClass, newInstallations.size())
            newInstallations.eachWithIndex { item, index ->
                java.lang.reflect.Array.set(arrayType, index, item)
            }
            mavenDescriptor.setInstallations(arrayType)
            
            logger.info("Maven-3.9 configured successfully")
        } else {
            logger.info("Maven-3.9 already configured")
        }
    }
} catch (Exception e) {
    logger.warning("Failed to configure Maven: ${e.message}")
    e.printStackTrace()
}

// Configure JDK
try {
    def jdkDescriptor = instance.getDescriptor("hudson.model.JDK")
    if (jdkDescriptor != null) {
        def jdkInstallations = jdkDescriptor.getInstallations()
        def jdkExists = jdkInstallations.any { it.name == "JDK-21" }
        
        if (!jdkExists) {
            // Try to find JDK 21
            def jdkHome = null
            def javaHome = System.getenv("JAVA_HOME")
            
            if (javaHome && javaHome.contains("21")) {
                jdkHome = javaHome
            } else {
                // Try common JDK 21 paths
                def possiblePaths = [
                    "/usr/lib/jvm/java-21-openjdk-amd64",
                    "/usr/lib/jvm/java-21-openjdk",
                    "/usr/lib/jvm/java-21",
                    "/opt/java/jdk-21",
                    "/usr/local/java/jdk-21"
                ]
                
                possiblePaths.each { path ->
                    if (new File(path).exists() && new File("${path}/bin/java").exists()) {
                        jdkHome = path
                        return true
                    }
                }
                
                // If not found, use JAVA_HOME or detected path
                if (jdkHome == null && javaHome) {
                    jdkHome = javaHome
                } else if (jdkHome == null) {
                    // Try to detect from current Java process
                    def javaPath = System.getProperty("java.home")
                    if (javaPath) {
                        jdkHome = javaPath
                    } else {
                        // Use default that matches the Jenkins container
                        jdkHome = "/opt/java/openjdk"
                    }
                }
            }
            
            logger.info("Configuring JDK-21 at: ${jdkHome}")
            
            // Create JDK installation using reflection
            def JDKClass = Class.forName("hudson.model.JDK")
            def jdkInstallation = JDKClass.newInstance("JDK-21", jdkHome)
            
            def newInstallations = jdkInstallations.toList()
            newInstallations.add(jdkInstallation)
            // Create array using Java reflection
            def arrayType = java.lang.reflect.Array.newInstance(JDKClass, newInstallations.size())
            newInstallations.eachWithIndex { item, index ->
                java.lang.reflect.Array.set(arrayType, index, item)
            }
            jdkDescriptor.setInstallations(arrayType)
            
            logger.info("JDK-21 configured successfully")
        } else {
            logger.info("JDK-21 already configured")
        }
    }
} catch (Exception e) {
    logger.warning("Failed to configure JDK: ${e.message}")
    e.printStackTrace()
}

// Save configuration
try {
    instance.save()
    logger.info("Tool configuration saved successfully")
} catch (Exception e) {
    logger.warning("Failed to save tool configuration: ${e.message}")
}

