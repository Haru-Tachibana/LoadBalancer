import jenkins.model.*
import java.util.logging.Logger

def logger = Logger.getLogger("")

// Wait for update center to be ready
Thread.sleep(5000)

def instance = Jenkins.getInstance()
def pm = instance.getPluginManager()
def uc = instance.getUpdateCenter()

// Update all sites first
uc.updateAllSites()
Thread.sleep(3000) // Wait for update center to refresh

// Install dependencies FIRST, then plugins that depend on them
def pluginsToInstall = [
    // Dependencies (install first)
    'oss-symbols-api',  // Required by maven-plugin and javadoc
    'prism-api',  // Required by junit
    'echarts-api',  // Required by junit
    'docker-java-api',  // Required by docker-plugin
    // Core plugins
    'git',
    'github',  // GitHub plugin for webhook support
    'github-branch-source',  // GitHub branch source for webhooks
    'workflow-aggregator',
    'docker-workflow',
    'pipeline-stage-view',
    'credentials',
    'plain-credentials',
    'ssh-credentials',
    'credentials-binding',
    // Plugins that depend on the above (install after dependencies)
    'docker-plugin',  // Requires docker-java-api
    'maven-plugin',  // Requires oss-symbols-api
    'junit',  // Requires prism-api and echarts-api
    'javadoc'  // Requires oss-symbols-api
]

def installed = false

pluginsToInstall.each { pluginId ->
    logger.info("Checking plugin: ${pluginId}")
    def plugin = pm.getPlugin(pluginId)
    
    if (plugin == null || !plugin.isActive()) {
        logger.info("Plugin ${pluginId} not installed or not active, installing...")
        
        // Get plugin from update center
        def updateCenterPlugin = uc.getPlugin(pluginId)
        if (updateCenterPlugin != null) {
            try {
                logger.info("Installing plugin: ${pluginId}")
                updateCenterPlugin.deploy(true).get() // Deploy and wait
                installed = true
                logger.info("Successfully installed: ${pluginId}")
            } catch (Exception e) {
                logger.warning("Failed to install ${pluginId}: ${e.message}")
            }
        } else {
            logger.warning("Plugin ${pluginId} not found in update center")
        }
    } else {
        logger.info("Plugin ${pluginId} is already installed and active")
    }
}

if (installed) {
    logger.info("Some plugins were installed. Saving configuration...")
    instance.save()
    logger.info("Configuration saved. Jenkins will need to be restarted for plugins to be fully active.")
    logger.info("You can restart Jenkins via: Manage Jenkins -> Restart Jenkins")
} else {
    logger.info("All required plugins are already installed or installation completed")
}
