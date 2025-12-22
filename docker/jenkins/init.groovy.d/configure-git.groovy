import jenkins.model.*
import hudson.plugins.git.*
import org.jenkinsci.plugins.workflow.job.WorkflowJob
import org.jenkinsci.plugins.workflow.cps.CpsScmFlowDefinition
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition
import java.util.logging.Logger

def logger = Logger.getLogger("")

// Configure Git plugin and create pipeline job connected to Gitea
def instance = Jenkins.getInstance()

// Wait a bit for plugins to be fully loaded
Thread.sleep(5000)

// Check for Git plugin
def gitPlugin = instance.pluginManager.getPlugin('git')
if (gitPlugin == null) {
    logger.warning("Git plugin not found. Job will be created but Git SCM will need manual configuration.")
} else {
    logger.info("Git plugin is installed: ${gitPlugin.getShortName()}")
}

// Gitea configuration - use environment variables or defaults
def giteaUrl = System.getenv('GITEA_URL') ?: 'http://gitea:3000'
def giteaUser = System.getenv('GITEA_USER') ?: 'gitea'
def repoName = System.getenv('GITEA_REPO_NAME') ?: 'cloud-storage-monorepo'
def repoUrl = "${giteaUrl}/${giteaUser}/${repoName}.git"
def branch = System.getenv('GITEA_BRANCH') ?: 'main'

logger.info("Configuring Jenkins job to connect to Gitea repository: ${repoUrl}")

// Create a pipeline job that pulls from Gitea
def jobName = 'cloud-storage-build'
def job = instance.getItem(jobName)

if (job == null) {
    logger.info("Creating Jenkins job: ${jobName}")
    
    try {
        // Create a new pipeline job
        job = new WorkflowJob(instance, jobName)
        instance.add(job, jobName)
        
        // Configure Git SCM for the pipeline
        if (gitPlugin != null) {
            try {
                // Create Git SCM configuration using UserRemoteConfig
                def userRemoteConfigs = [
                    new UserRemoteConfig(repoUrl, null, null, null)
                ]
                def branches = [
                    new BranchSpec("*/${branch}")
                ]
                
                // Create Git SCM with proper configuration
                def gitScm = new GitSCM(userRemoteConfigs, branches, false, [], null, null, [])
                
                // Configure pipeline to use Jenkinsfile from Git
                def flowDefinition = new CpsScmFlowDefinition(gitScm, 'Jenkinsfile')
                job.setDefinition(flowDefinition)
                
                logger.info("Job '${jobName}' configured with Git SCM from Gitea: ${repoUrl}")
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
                def fallbackDefinition = new CpsFlowDefinition(fallbackPipeline, true)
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
            def basicDefinition = new CpsFlowDefinition(basicPipeline, true)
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
    
    // Update existing job if Git SCM is not configured
    if (gitPlugin != null && job instanceof WorkflowJob) {
        try {
            def definition = job.getDefinition()
            if (definition == null || !(definition instanceof CpsScmFlowDefinition)) {
                logger.info("Updating existing job with Git SCM configuration")
                def userRemoteConfigs = [
                    new UserRemoteConfig(repoUrl, null, null, null)
                ]
                def branches = [
                    new BranchSpec("*/${branch}")
                ]
                def gitScm = new GitSCM(userRemoteConfigs, branches, false, [], null, null, [])
                def flowDefinition = new CpsScmFlowDefinition(gitScm, 'Jenkinsfile')
                job.setDefinition(flowDefinition)
                instance.save()
                logger.info("Updated job '${jobName}' with Git SCM configuration")
            }
        } catch (Exception e) {
            logger.warning("Could not update existing job: ${e.message}")
        }
    }
}

