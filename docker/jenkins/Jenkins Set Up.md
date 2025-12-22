# Jenkins CI/CD Configuration

This directory contains Jenkins configuration files for automated build and test workflows.

## Files

- `init.groovy.d/configure-git.groovy` - Automatically configures Git plugin and creates pipeline job connected to Gitea
- `init.groovy.d/install-plugins.groovy` - Installs required Jenkins plugins
- `jenkins.yaml` - Jenkins configuration as code (JCasC)

## Setup Instructions

### Prerequisites

1. **Gitea must be running and configured:**
   ```bash
   docker-compose up -d gitea
   ```
   - Access Gitea at: http://localhost:3001
   - Complete initial setup (create admin user)
   - Create repository `cloud-storage-monorepo` (see `docker/gitea/README.md`)

2. **Initialize repository in Gitea:**
   ```bash
   chmod +x docker/gitea/init-repo.sh
   docker/gitea/init-repo.sh
   ```

### Start Jenkins

1. **Start Jenkins container:**
   ```bash
   docker-compose up -d jenkins
   ```

2. **Access Jenkins UI:**
   - URL: http://localhost:8085
   - Initial admin password: Check logs with `docker-compose logs jenkins | grep -A 5 "Please use"`

3. **Configure Jenkins to use Gitea:**

   The Jenkins job `cloud-storage-build` is automatically created on first startup. However, you may need to configure Git credentials.

   **Option A: Automatic Configuration (Recommended)**
   
   Jenkins is pre-configured via environment variables in `docker-compose.yml`:
   - `GITEA_URL=http://gitea:3000`
   - `GITEA_USER=gitea`
   - `GITEA_REPO_NAME=cloud-storage-monorepo`
   - `GITEA_BRANCH=main`
   
   The job will be created automatically, but you may need to add Git credentials:
   
   1. Go to Jenkins → Manage Jenkins → Credentials
   2. Add Credentials:
      - Kind: Username with password
      - Username: Your Gitea username
      - Password: Your Gitea password or access token
      - ID: `gitea-credentials`
   3. Update the job to use these credentials

   **Option B: Manual Configuration**
   
   1. Go to Jenkins Dashboard → `cloud-storage-build` → Configure
   2. Under "Pipeline" → "Definition": Select "Pipeline script from SCM"
   3. SCM: Git
   4. Repository URL: `http://gitea:3000/username/cloud-storage-monorepo.git`
      - Replace `username` with your Gitea username
   5. Credentials: Select or add your Gitea credentials
   6. Branch: `*/main` (or your branch name)
   7. Script Path: `Jenkinsfile`
   8. Save

### Configure Webhook (Automatic Builds on Push)

1. **Get Gitea access token:**
   - Go to Gitea → Settings → Applications
   - Generate New Token
   - Scopes: `repo`, `read:user`

2. **Configure webhook in Gitea:**
   - Go to your repository → Settings → Webhooks
   - Add Webhook → Gitea
   - **Payload URL**: `http://jenkins:8080/github-webhook/`
     - Note: Use internal Docker network URL (`jenkins:8080`), not `localhost`
   - **Content Type**: `application/json`
   - **Secret**: (optional) Can leave empty
   - **Trigger On**: Check "Push" events
   - Save webhook

3. **Test webhook:**
   - Make a commit and push to your repository
   - Check Jenkins → `cloud-storage-build` → Build History
   - Build should trigger automatically

## Required Plugins

The following plugins are automatically installed:
- Git Plugin
- Pipeline Plugin (workflow-aggregator)
- Maven Plugin
- Docker Workflow Plugin
- Docker Plugin
- JUnit Plugin

## Pipeline Stages

The pipeline defined in `Jenkinsfile` includes:

1. **Checkout** - Pulls latest code from Gitea
2. **Build** - Compiles all modules with Maven
3. **Test** - Runs unit tests
4. **Package** - Creates JAR files
5. **Build Docker Images** - Builds Docker images
6. **Integration Tests** - Starts services and runs integration tests

## Integration with Gitea

### Automatic Configuration

Jenkins is configured (via `init.groovy.d/configure-git.groovy`) to:
- Connect to Gitea repository automatically on startup
- Use environment variables from `docker-compose.yml`
- Create pipeline job `cloud-storage-build`
- Use `Jenkinsfile` from the repository for pipeline definition

### Repository URL

Jenkins connects to Gitea using the internal Docker network:
- Internal URL: `http://gitea:3000/username/cloud-storage-monorepo.git`
- External URL: `http://localhost:3001/username/cloud-storage-monorepo.git`

### Troubleshooting

**Job not connecting to Gitea:**
- Verify Gitea is running: `docker-compose ps gitea`
- Check repository exists in Gitea
- Verify credentials are configured in Jenkins
- Check Jenkins logs: `docker-compose logs jenkins`

**Webhook not triggering builds:**
- Verify webhook URL uses internal network: `http://jenkins:8080/github-webhook/`
- Check Gitea webhook delivery logs
- Check Jenkins logs for webhook requests

**Build failing:**
- Check build logs in Jenkins UI
- Verify Maven and JDK tools are configured
- Ensure Docker is accessible from Jenkins container
