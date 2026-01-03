// Script to install Jenkins plugins programmatically
// Run this in Jenkins Script Console: http://localhost:8085/script

import jenkins.model.*
import hudson.model.*
import java.util.concurrent.Future

def instance = Jenkins.getInstance()
def updateCenter = instance.getUpdateCenter()
def pm = instance.getPluginManager()

// Update all update sites first
updateCenter.updateAllSites()
Thread.sleep(5000) // Wait for update sites to refresh

// List of plugins to install
def pluginsToInstall = [
    'workflow-aggregator',  // Pipeline plugin (MOST IMPORTANT!)
    'git',
    'credentials',
    'maven-plugin',
    'junit',
    'docker-workflow',
    'timestamper'
]

println "Checking and installing plugins..."
def installedCount = 0
def skippedCount = 0
def failedPlugins = []

pluginsToInstall.each { pluginId ->
    def plugin = pm.getPlugin(pluginId)
    if (plugin == null || !plugin.isActive()) {
        println "Installing plugin: ${pluginId}"
        try {
            def pluginToInstall = updateCenter.getPlugin(pluginId)
            if (pluginToInstall != null) {
                def future = pluginToInstall.deploy()
                future.get() // Wait for installation
                println "✓ Successfully installed: ${pluginId}"
                installedCount++
            } else {
                println "✗ Plugin not found in update center: ${pluginId}"
                failedPlugins.add(pluginId)
            }
        } catch (Exception e) {
            println "✗ Failed to install ${pluginId}: ${e.message}"
            failedPlugins.add(pluginId)
        }
    } else {
        println "✓ Already installed: ${pluginId}"
        skippedCount++
    }
}

println ""
println "========================================"
println "Installation Summary:"
println "  Installed: ${installedCount}"
println "  Already installed: ${skippedCount}"
println "  Failed: ${failedPlugins.size()}"
if (failedPlugins.size() > 0) {
    println "  Failed plugins: ${failedPlugins.join(', ')}"
}
println "========================================"
println ""
println "IMPORTANT: Restart Jenkins for plugins to take effect!"
println "Run this command: instance.restart()"
println "Or restart via: http://localhost:8085/restart"

