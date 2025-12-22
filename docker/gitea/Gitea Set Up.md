# Gitea Setup Guide

This directory contains scripts and configuration for setting up Gitea as the version control server for the Cloud Storage project.

## Quick Setup

### 1. Start Gitea Container

```bash
docker-compose up -d gitea
```

Wait for Gitea to be fully initialized (check logs):
```bash
docker-compose logs -f gitea
```

### 2. Initial Gitea Configuration

Access Gitea at: http://localhost:3001

**First-time setup:**
1. Database: Use SQLite (already configured)
2. Application URL: `http://localhost:3001`
3. Create admin user (remember credentials for later)

### 3. Initialize Repository in Gitea

Run the initialization script to create and push the repository:

```bash
# Make script executable
chmod +x docker/gitea/init-repo.sh

# Run the script (customize environment variables if needed)
GITEA_URL=http://localhost:3001 \
GITEA_USER=your_gitea_username \
GITEA_PASSWORD=your_gitea_password \
REPO_OWNER=your_username \
docker/gitea/init-repo.sh
```

**Or manually:**

1. **Create repository in Gitea UI:**
   - Login to http://localhost:3001
   - Click "+" → "New Repository"
   - Name: `cloud-storage-monorepo`
   - Make it public (or private)
   - Click "Create Repository"

2. **Push code to Gitea:**
   ```bash
   # Initialize git if not already done
   git init
   git config user.name "Your Name"
   git config user.email "your.email@example.com"
   
   # Add Gitea remote (replace with your Gitea URL and username)
   git remote add gitea http://localhost:3001/username/cloud-storage-monorepo.git
   
   # Add and commit files
   git add .
   git commit -m "Initial commit"
   
   # Push to Gitea
   git push -u gitea main
   ```

### 4. Generate Access Token (for Jenkins)

1. Go to Gitea → Settings → Applications
2. Generate New Token
3. Give it a name: "Jenkins CI/CD"
4. Select scopes: `repo`, `read:user`
5. Copy the token (you'll need it for Jenkins configuration)

### 5. Configure Jenkins to Use Gitea

#### Option A: Automatic Configuration (using environment variables)

Set environment variables in `docker-compose.yml`:
```yaml
jenkins:
  environment:
    - GITEA_URL=http://gitea:3000
    - GITEA_USER=your_username
    - GITEA_REPO_NAME=cloud-storage-monorepo
    - GITEA_BRANCH=main
```

#### Option B: Manual Configuration

1. Access Jenkins: http://localhost:8085
2. Go to Dashboard → cloud-storage-build → Configure
3. Under "Pipeline" → "Definition": Select "Pipeline script from SCM"
4. SCM: Git
5. Repository URL: `http://gitea:3000/username/cloud-storage-monorepo.git`
   - Or from host: `http://localhost:3001/username/cloud-storage-monorepo.git`
6. Credentials: Add Gitea credentials (username/password or token)
7. Branch: `*/main` (or your branch name)
8. Script Path: `Jenkinsfile`
9. Save

### 6. Configure Webhook (Automatic Builds)

1. Go to Gitea repository → Settings → Webhooks
2. Add Webhook → Gitea
3. **Payload URL**: `http://jenkins:8080/github-webhook/`
   - Or: `http://localhost:8085/github-webhook/` (from host)
4. **Content Type**: `application/json`
5. **Trigger On**: Check "Push" events
6. Save webhook

**Test the webhook:**
- Make a commit and push to the repository
- Jenkins should automatically trigger a build

## Configuration Files

- `init-repo.sh` - Script to initialize repository in Gitea
- `README.md` - This file

## Troubleshooting

### Gitea not accessible
- Check if container is running: `docker-compose ps gitea`
- Check logs: `docker-compose logs gitea`
- Verify port mapping: Gitea should be on port 3001 (host) → 3000 (container)

### Jenkins cannot clone from Gitea
- Verify Jenkins and Gitea are on the same Docker network
- Check repository URL in Jenkins job configuration
- Verify credentials are correct
- Check Gitea logs for authentication errors

### Webhook not triggering builds
- Verify webhook URL is correct (use internal Docker network URL: `http://jenkins:8080/github-webhook/`)
- Check Gitea webhook delivery logs
- Check Jenkins logs for webhook requests

## Integration with Jenkins

Jenkins is automatically configured (via `docker/jenkins/init.groovy.d/configure-git.groovy`) to:
- Connect to Gitea repository
- Use the `Jenkinsfile` for pipeline definition
- Trigger builds on code changes (with webhook setup)

## Environment Variables

The initialization script supports these environment variables:

- `GITEA_URL` - Gitea server URL (default: http://localhost:3001)
- `GITEA_USER` - Gitea username for API operations
- `GITEA_PASSWORD` - Gitea password or token
- `REPO_NAME` - Repository name (default: cloud-storage-monorepo)
- `REPO_OWNER` - Repository owner (default: gitea)
