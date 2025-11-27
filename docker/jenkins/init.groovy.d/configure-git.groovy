import jenkins.model.*
import hudson.plugins.git.*
import org.jenkinsci.plugins.workflow.job.WorkflowJob
import org.jenkinsci.plugins.workflow.multibranch.WorkflowMultiBranchProject
import org.jenkinsci.plugins.workflow.cps.CpsScmFlowDefinition
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition

// Configure Git plugin and create pipeline job connected to Gitea
def instance = Jenkins.getInstance()

// Wait for plugins to be installed (especially Git plugin)
def gitPlugin = instance.pluginManager.getPlugin('git')
if (gitPlugin == null) {
    println("WARNING: Git plugin not found. Job will be created but Git SCM will need manual configuration.")
} else {
    println("Git plugin is installed: ${gitPlugin.getShortName()}")
}

// Gitea configuration - use environment variables or defaults
def giteaUrl = System.getenv('GITEA_URL') ?: 'http://gitea:3000'
def giteaUser = System.getenv('GITEA_USER') ?: 'gitea'
def repoName = System.getenv('GITEA_REPO_NAME') ?: 'cloud-storage-monorepo'
def repoUrl = "${giteaUrl}/${giteaUser}/${repoName}.git"
def branch = System.getenv('GITEA_BRANCH') ?: 'main'

println("Configuring Jenkins job to connect to Gitea repository: ${repoUrl}")

// Create a pipeline job that pulls from Gitea
def jobName = 'cloud-storage-build'
def job = instance.getItem(jobName)

if (job == null) {
    println("Creating Jenkins job: ${jobName}")
    
    // Create a new pipeline job
    job = new WorkflowJob(instance, jobName)
    instance.add(job, jobName)
    
    // Configure Git SCM for the pipeline
    if (gitPlugin != null) {
        try {
            // Create Git SCM configuration
            def gitScm = new GitSCM(repoUrl)
            gitScm.setBranches([new BranchSpec("*/${branch}")])
            
            // Configure pipeline to use Jenkinsfile from Git
            def flowDefinition = new CpsScmFlowDefinition(gitScm, 'Jenkinsfile')
            job.setDefinition(flowDefinition)
            
            println("Job '${jobName}' configured with Git SCM from Gitea: ${repoUrl}")
        } catch (Exception e) {
            println("ERROR: Could not configure Git SCM automatically: ${e.message}")
            println("You will need to configure the Git repository URL manually in Jenkins UI.")
            
            // Fallback: Create job with inline pipeline that can be updated later
            def fallbackPipeline = '''
pipeline {
    agent any
    
    tools {
        maven 'Maven-3.9'
        jdk 'JDK-21'
    }
    
    stages {
        stage('Checkout') {
            steps {
                echo 'Configure Git repository URL in Jenkins job settings'
                script {
                    error('Git repository not configured. Please configure Git SCM in job settings.')
                }
            }
        }
    }
}
'''
            def fallbackDefinition = new CpsFlowDefinition(fallbackPipeline, true)
            job.setDefinition(fallbackDefinition)
        }
    } else {
        println("Git plugin not available, creating job without Git SCM configuration")
    }
    
    println("Job '${jobName}' created successfully")
} else {
    println("Job '${jobName}' already exists - skipping creation")
}

instance.save()

