import jenkins.model.*
import java.util.logging.Logger

def logger = Logger.getLogger("")

// Wait for credentials plugin to be loaded
def instance = Jenkins.getInstance()
def maxWait = 30
def waited = 0
while (waited < maxWait) {
    def credentialsPlugin = instance.pluginManager.getPlugin('credentials')
    if (credentialsPlugin != null && credentialsPlugin.isActive()) {
        break
    }
    Thread.sleep(1000)
    waited++
    logger.info("Waiting for credentials plugin to load... (${waited}s)")
}
Thread.sleep(2000)

// Try to load credentials classes dynamically
def DomainClass
def UsernamePasswordCredentialsImplClass
def CredentialsScopeClass

try {
    DomainClass = Class.forName('com.cloudbees.plugins.credentials.domains.Domain')
    UsernamePasswordCredentialsImplClass = Class.forName('com.cloudbees.plugins.credentials.impl.UsernamePasswordCredentialsImpl')
    CredentialsScopeClass = Class.forName('com.cloudbees.plugins.credentials.CredentialsScope')
    logger.info("Successfully loaded credentials plugin classes")
} catch (ClassNotFoundException e) {
    logger.severe("Failed to load credentials classes: ${e.message}")
    logger.severe("Credentials plugin may not be fully loaded. Credential creation will be skipped.")
    return
}

// Get credentials store
def domain = DomainClass.global()
def store = instance.getExtensionList('com.cloudbees.plugins.credentials.SystemCredentialsProvider')[0].getStore()

// Olympus credentials configuration
def credentialsId = System.getenv('OLYMPUS_CREDENTIALS_ID') ?: 'olympus-credentials'
def olympusUser = System.getenv('OLYMPUS_USER') ?: 'n1373616'
def olympusPassword = System.getenv('OLYMPUS_PASSWORD') ?: ''

logger.info("Configuring Olympus credentials with ID: ${credentialsId}")

// Check if credentials already exist
def existingCredentials = store.getCredentials(domain).findAll { 
    it.id == credentialsId 
}

if (existingCredentials.isEmpty()) {
    if (olympusPassword && !olympusPassword.isEmpty()) {
        try {
            // Create username/password credentials using dynamic class loading
            def globalScope = CredentialsScopeClass.GLOBAL
            def credentials = UsernamePasswordCredentialsImplClass.newInstance(
                globalScope,
                credentialsId,
                "Olympus Git Credentials for ${olympusUser}",
                olympusUser,
                olympusPassword
            )
            
            store.addCredentials(domain, credentials)
            logger.info("Successfully created credentials: ${credentialsId}")
            instance.save()
        } catch (Exception e) {
            logger.warning("Failed to create credentials automatically: ${e.message}")
            e.printStackTrace()
            logger.warning("Please create credentials manually in Jenkins UI:")
            logger.warning("  - Go to Manage Jenkins -> Credentials -> System -> Global credentials")
            logger.warning("  - Add Credentials -> Username with password")
            logger.warning("  - Username: ${olympusUser}")
            logger.warning("  - Password: [Your Olympus password]")
            logger.warning("  - ID: ${credentialsId}")
        }
    } else {
        logger.warning("OLYMPUS_PASSWORD environment variable not set. Cannot create credentials automatically.")
        logger.warning("To enable automatic credential creation, add OLYMPUS_PASSWORD to docker-compose.yml:")
        logger.warning("  environment:")
        logger.warning("    - OLYMPUS_PASSWORD=your_password_here")
        logger.warning("")
        logger.warning("Alternatively, create credentials manually in Jenkins UI:")
        logger.warning("  - Go to Manage Jenkins -> Credentials -> System -> Global credentials")
        logger.warning("  - Add Credentials -> Username with password")
        logger.warning("  - Username: ${olympusUser}")
        logger.warning("  - Password: [Your Olympus password]")
        logger.warning("  - ID: ${credentialsId}")
    }
} else {
    logger.info("Credentials '${credentialsId}' already exist, skipping creation")
}

