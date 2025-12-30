import jenkins.model.*
import java.util.logging.Logger

def logger = Logger.getLogger("")

// Configure Git plugin and create pipeline job connected to Olympus
def instance = Jenkins.getInstance()

// Wait for plugins to be fully loaded (workflow plugins need more time)
def maxWait = 30 // seconds
def waited = 0
while (waited < maxWait) {
    def workflowPlugin = instance.pluginManager.getPlugin('workflow-aggregator')
    if (workflowPlugin != null && workflowPlugin.isActive()) {
        break
    }
    Thread.sleep(1000)
    waited++
    logger.info("Waiting for workflow plugins to load... (${waited}s)")
}
Thread.sleep(3000) // Additional wait for classes to be available

// Try to load classes dynamically
def WorkflowJobClass
def CpsScmFlowDefinitionClass
def CpsFlowDefinitionClass
def GitSCMClass
def BranchSpecClass
def UserRemoteConfigClass

try {
    WorkflowJobClass = Class.forName('org.jenkinsci.plugins.workflow.job.WorkflowJob')
    CpsScmFlowDefinitionClass = Class.forName('org.jenkinsci.plugins.workflow.cps.CpsScmFlowDefinition')
    CpsFlowDefinitionClass = Class.forName('org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition')
    GitSCMClass = Class.forName('hudson.plugins.git.GitSCM')
    BranchSpecClass = Class.forName('hudson.plugins.git.BranchSpec')
    UserRemoteConfigClass = Class.forName('hudson.plugins.git.UserRemoteConfig')
    logger.info("Successfully loaded workflow and git plugin classes")
} catch (ClassNotFoundException e) {
    logger.severe("Failed to load required classes: ${e.message}")
    logger.severe("Workflow plugins may not be fully loaded. Job creation will be skipped.")
    return
}

// Check for Git plugin
def gitPlugin = instance.pluginManager.getPlugin('git')
if (gitPlugin == null) {
    logger.warning("Git plugin not found. Job will be created but Git SCM will need manual configuration.")
} else {
    logger.info("Git plugin is installed: ${gitPlugin.getShortName()}")
}

// Olympus repository configuration - use environment variables or defaults
def olympusUrl = System.getenv('OLYMPUS_URL') ?: 'https://olympus.ntu.ac.uk'
def olympusUser = System.getenv('OLYMPUS_USER') ?: 'n1373616'
def repoName = System.getenv('OLYMPUS_REPO_NAME') ?: 'LoadBalancer'
def repoUrl = "${olympusUrl}/${olympusUser}/${repoName}.git"
def branch = System.getenv('OLYMPUS_BRANCH') ?: 'main'
def credentialsId = System.getenv('OLYMPUS_CREDENTIALS_ID') ?: null

logger.info("Configuring Jenkins job to connect to Olympus repository: ${repoUrl}")

// Create a pipeline job that pulls from Olympus
def jobName = 'LoadBalancer-build'
def job = instance.getItem(jobName)

if (job == null) {
    logger.info("Creating Jenkins job: ${jobName}")
    
    try {
        // Create a new pipeline job
        job = WorkflowJobClass.newInstance(instance, jobName)
        instance.add(job, jobName)
        
        // Configure Git SCM for the pipeline
        if (gitPlugin != null) {
            try {
                // Create Git SCM configuration using UserRemoteConfig
                // Constructor: UserRemoteConfig(String url, String refspec, String credentialsId, String name)
                // credentialsId can be set via OLYMPUS_CREDENTIALS_ID environment variable
                def userRemoteConfigs = [
                    UserRemoteConfigClass.newInstance(repoUrl, "", credentialsId, "")
                ]
                def branches = [
                    BranchSpecClass.newInstance("*/${branch}")
                ]
                
                // Create Git SCM with proper configuration
                def gitScm = GitSCMClass.newInstance(userRemoteConfigs, branches, false, [], null, null, [])
                
                // Configure pipeline to use Jenkinsfile from Git
                def flowDefinition = CpsScmFlowDefinitionClass.newInstance(gitScm, 'Jenkinsfile')
                job.setDefinition(flowDefinition)
                
                // Configure webhook trigger (GitHub push events)
                try {
                    def GitHubPushTriggerClass = Class.forName('com.cloudbees.jenkins.GitHubPushTrigger')
                    def trigger = GitHubPushTriggerClass.newInstance()
                    job.addTrigger(trigger)
                    logger.info("Webhook trigger configured for job '${jobName}'")
                    logger.info("Webhook URL: http://jenkins:8080/github-webhook/ (internal) or http://localhost:8085/github-webhook/ (external)")
                } catch (ClassNotFoundException e) {
                    logger.warning("GitHub plugin not available - webhook trigger not configured. Install GitHub plugin for automatic builds on push.")
                    logger.warning("You can still trigger builds manually or configure webhook in Olympus repository settings.")
                }
                
                logger.info("Job '${jobName}' configured with Git SCM from Olympus: ${repoUrl}")
            } catch (Exception e) {
                logger.severe("ERROR: Could not configure Git SCM automatically: ${e.message}")
                e.printStackTrace()
                logger.info("Creating job with fallback pipeline definition")
                
                // Fallback: Create job with inline pipeline that can be updated later
                def fallbackPipeline = """
pipeline {
    agent any
    
    tools {
        maven 'Maven-3.9'
        jdk 'JDK-21'
    }
    
    stages {
        stage('Checkout') {
            steps {
                echo 'Please configure Git repository URL in Jenkins job settings'
                echo 'Repository URL: ${repoUrl}'
                echo 'Branch: ${branch}'
                script {
                    error('Git repository not configured. Please configure Git SCM in job settings.')
                }
            }
        }
    }
}
"""
                def fallbackDefinition = CpsFlowDefinitionClass.newInstance(fallbackPipeline, true)
                job.setDefinition(fallbackDefinition)
            }
        } else {
            logger.warning("Git plugin not available, creating job without Git SCM configuration")
            // Create job with basic pipeline
            def basicPipeline = """
pipeline {
    agent any
    
    tools {
        maven 'Maven-3.9'
        jdk 'JDK-21'
    }
    
    stages {
        stage('Build') {
            steps {
                echo 'Please install Git plugin and configure repository: ${repoUrl}'
            }
        }
    }
}
"""
            def basicDefinition = CpsFlowDefinitionClass.newInstance(basicPipeline, true)
            job.setDefinition(basicDefinition)
        }
        
        instance.save()
        logger.info("Job '${jobName}' created successfully")
    } catch (Exception e) {
        logger.severe("Failed to create Jenkins job: ${e.message}")
        e.printStackTrace()
    }
} else {
    logger.info("Job '${jobName}' already exists - skipping creation")
    
    // Update existing job if Git SCM is not configured or credentials are missing
    if (gitPlugin != null && WorkflowJobClass.isInstance(job)) {
        try {
            def definition = job.getDefinition()
            def needsUpdate = false
            
            if (definition == null || !(CpsScmFlowDefinitionClass.isInstance(definition))) {
                needsUpdate = true
                logger.info("Updating existing job with Git SCM configuration")
            } else if (CpsScmFlowDefinitionClass.isInstance(definition) && credentialsId) {
                // Check if credentials are configured
                def scm = definition.getScm()
                if (scm != null && GitSCMClass.isInstance(scm)) {
                    def userRemoteConfigs = scm.getUserRemoteConfigs()
                    if (userRemoteConfigs == null || userRemoteConfigs.isEmpty() || 
                        userRemoteConfigs[0].getCredentialsId() != credentialsId) {
                        needsUpdate = true
                        logger.info("Updating existing job Git SCM credentials")
                    }
                }
            }
            
            if (needsUpdate && credentialsId) {
                try {
                    // Use setter methods to properly configure UserRemoteConfig
                    def userRemoteConfig = UserRemoteConfigClass.newInstance(repoUrl, null, null, null)
                    // Set credentials using reflection to call setCredentialsId method
                    def setCredentialsIdMethod = UserRemoteConfigClass.getMethod("setCredentialsId", String.class)
                    setCredentialsIdMethod.invoke(userRemoteConfig, credentialsId)
                    
                    def userRemoteConfigs = [userRemoteConfig]
                    def branches = [
                        BranchSpecClass.newInstance("*/${branch}")
                    ]
                    def gitScm = GitSCMClass.newInstance(userRemoteConfigs, branches, false, [], null, null, [])
                    def flowDefinition = CpsScmFlowDefinitionClass.newInstance(gitScm, 'Jenkinsfile')
                    job.setDefinition(flowDefinition)
                    instance.save()
                    logger.info("Updated job '${jobName}' with Git SCM configuration and credentials")
                } catch (Exception e) {
                    logger.warning("Could not update job using setter methods: ${e.message}")
                    // Fallback to constructor approach
                    def userRemoteConfigs = [
                        UserRemoteConfigClass.newInstance(repoUrl, "", credentialsId, "")
                    ]
                    def branches = [
                        BranchSpecClass.newInstance("*/${branch}")
                    ]
                    def gitScm = GitSCMClass.newInstance(userRemoteConfigs, branches, false, [], null, null, [])
                    def flowDefinition = CpsScmFlowDefinitionClass.newInstance(gitScm, 'Jenkinsfile')
                    job.setDefinition(flowDefinition)
                    instance.save()
                    logger.info("Updated job '${jobName}' with Git SCM configuration (fallback method)")
                }
            }
        } catch (Exception e) {
            logger.warning("Could not update existing job: ${e.message}")
            e.printStackTrace()
        }
    }
}

