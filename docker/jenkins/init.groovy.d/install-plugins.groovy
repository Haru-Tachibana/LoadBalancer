import jenkins.model.*
import java.util.logging.Logger

def logger = Logger.getLogger("")
def installed = false
def initialized = false

def pluginParameter = [
    'git',
    'workflow-aggregator',
    'maven-plugin',
    'docker-workflow',
    'docker-plugin',
    'pipeline-stage-view',
    'junit',
    'credentials',
    'plain-credentials',
    'ssh-credentials',
    'credentials-binding'
]

def instance = Jenkins.getInstance()
def pm = instance.getPluginManager()
def uc = instance.getUpdateCenter()

uc.updateAllSites()

pluginParameter.each {
    logger.info("Checking ${it}")
    def plugin = pm.getPlugin(it)
    if (!plugin) {
        logger.info("Looking UpdateCenter for ${it}")
        if (!initialized) {
            uc.updateAllSites()
            initialized = true
        }
        def updateCenterPlugin = uc.getPlugin(it)
        if (updateCenterPlugin) {
            logger.info("Installing ${it}")
            updateCenterPlugin.deploy()
            installed = true
        }
    } else {
        logger.info("${it} already installed")
    }
}

if (installed) {
    logger.info("Plugins installed, initializing a restart!")
    instance.save()
    instance.doSafeRestart()
}

