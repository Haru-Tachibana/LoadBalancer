#!/bin/bash
# Script to initialize the repository in Gitea and push the code
# This should be run after Gitea container is running and configured

set -e

# Configuration
GITEA_URL="${GITEA_URL:-http://localhost:3001}"
GITEA_USER="${GITEA_USER:-gitea}"
GITEA_PASSWORD="${GITEA_PASSWORD:-gitea}"
REPO_NAME="${REPO_NAME:-cloud-storage-monorepo}"
REPO_OWNER="${REPO_OWNER:-gitea}"

echo "=== Initializing repository in Gitea ==="
echo "Gitea URL: ${GITEA_URL}"
echo "Repository: ${REPO_OWNER}/${REPO_NAME}"

# Check if we're in a git repository
if [ ! -d .git ]; then
    echo "Initializing local git repository..."
    git init
    git config user.name "Cloud Storage CI/CD"
    git config user.email "jenkins@cloudstorage.local"
fi

# Check if remote already exists
if git remote get-url gitea >/dev/null 2>&1; then
    echo "Remote 'gitea' already exists, updating URL..."
    git remote set-url gitea "${GITEA_URL}/${REPO_OWNER}/${REPO_NAME}.git"
else
    echo "Adding Gitea remote..."
    git remote add gitea "${GITEA_URL}/${REPO_OWNER}/${REPO_NAME}.git"
fi

# Wait for Gitea to be ready
echo "Waiting for Gitea to be ready..."
max_attempts=30
attempt=0
while [ $attempt -lt $max_attempts ]; do
    if curl -s -f "${GITEA_URL}/api/v1/version" >/dev/null 2>&1; then
        echo "Gitea is ready!"
        break
    fi
    attempt=$((attempt + 1))
    echo "Attempt ${attempt}/${max_attempts}: Waiting for Gitea..."
    sleep 2
done

if [ $attempt -eq $max_attempts ]; then
    echo "ERROR: Gitea is not responding. Please ensure Gitea is running."
    exit 1
fi

# Create repository in Gitea using API (if not exists)
echo "Creating repository in Gitea (if not exists)..."
REPO_EXISTS=$(curl -s -o /dev/null -w "%{http_code}" \
    -u "${GITEA_USER}:${GITEA_PASSWORD}" \
    "${GITEA_URL}/api/v1/repos/${REPO_OWNER}/${REPO_NAME}")

if [ "$REPO_EXISTS" = "404" ]; then
    echo "Repository does not exist, creating it..."
    curl -X POST \
        -u "${GITEA_USER}:${GITEA_PASSWORD}" \
        -H "Content-Type: application/json" \
        -d "{
            \"name\": \"${REPO_NAME}\",
            \"description\": \"Cloud Storage Distributed System Monorepo\",
            \"private\": false,
            \"auto_init\": false
        }" \
        "${GITEA_URL}/api/v1/user/repos" || {
        echo "ERROR: Failed to create repository. Please create it manually in Gitea UI."
        exit 1
    }
    echo "Repository created successfully!"
elif [ "$REPO_EXISTS" = "200" ]; then
    echo "Repository already exists in Gitea."
else
    echo "WARNING: Unexpected response from Gitea API. Please check repository manually."
fi

# Add all files and commit if needed
if [ -z "$(git status --porcelain)" ]; then
    echo "Working directory is clean."
else
    echo "Staging all changes..."
    git add .
    
    if git diff --cached --quiet; then
        echo "No changes to commit."
    else
        echo "Committing changes..."
        git commit -m "Initial commit: Cloud Storage Distributed System" || {
            echo "No changes to commit or commit failed."
        }
    fi
fi

# Push to Gitea
echo "Pushing code to Gitea..."
BRANCH=$(git branch --show-current || echo "main")
if [ -z "$BRANCH" ]; then
    git checkout -b main || true
    BRANCH="main"
fi

# Configure git to use HTTP for authentication
git remote set-url gitea "${GITEA_URL}/${REPO_OWNER}/${REPO_NAME}.git"

# Push (will prompt for credentials if not using token)
echo "Pushing to ${BRANCH} branch..."
if git push -u gitea "${BRANCH}" 2>&1 | grep -q "Authentication failed\|fatal: Authentication failed"; then
    echo ""
    echo "=== AUTHENTICATION REQUIRED ==="
    echo "Please configure Git credentials or use a token:"
    echo ""
    echo "Option 1: Use Gitea UI to generate a token, then:"
    echo "  git remote set-url gitea http://${GITEA_USER}:\${TOKEN}@gitea:3000/${REPO_OWNER}/${REPO_NAME}.git"
    echo ""
    echo "Option 2: Push manually:"
    echo "  git push -u gitea ${BRANCH}"
    echo ""
    echo "Repository URL: ${GITEA_URL}/${REPO_OWNER}/${REPO_NAME}"
    exit 1
else
    echo "Code pushed successfully to Gitea!"
fi

echo ""
echo "=== Repository Setup Complete ==="
echo "Repository URL: ${GITEA_URL}/${REPO_OWNER}/${REPO_NAME}"
echo "Branch: ${BRANCH}"
echo ""
echo "Next steps:"
echo "1. Configure Jenkins job with repository URL: ${GITEA_URL}/${REPO_OWNER}/${REPO_NAME}.git"
echo "2. Set up webhook in Gitea: ${GITEA_URL}/${REPO_OWNER}/${REPO_NAME}/settings/hooks"
echo "   Webhook URL: http://jenkins:8080/github-webhook/"

