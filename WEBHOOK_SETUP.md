# Jenkins Webhook Setup for Automatic Builds

## Overview
Jenkins is configured to trigger builds automatically when code is pushed to Olympus. **No polling** - builds trigger instantly via webhooks.

## How It Works

1. **You push code** to Olympus repository
2. **Olympus sends webhook** to Jenkins
3. **Jenkins triggers build** immediately (no waiting, no polling)

## Setup Steps

### 1. Install GitHub Plugin (if not already installed)
The GitHub plugin is automatically installed via `install-plugins.groovy`. If you need to install manually:
- Go to Jenkins → Manage Jenkins → Manage Plugins
- Search for "GitHub plugin"
- Install and restart Jenkins

### 2. Configure Webhook in Olympus

1. Go to your Olympus repository: `https://olympus.ntu.ac.uk/n1373616/LoadBalancer`
2. Click **Settings** → **Webhooks** → **Add webhook**
3. Configure:
   - **Payload URL**: 
     - If Jenkins is accessible from internet: `http://your-public-ip:8085/github-webhook/`
     - If Jenkins is only local: `http://localhost:8085/github-webhook/` (for testing)
   - **Content type**: `application/json`
   - **Secret**: (optional, can leave empty)
   - **Which events**: Select "Just the push event"
   - **Active**: ✓ (checked)
4. Click **Add webhook**

### 3. Verify Webhook Configuration

1. After adding webhook, Olympus will show a "Recent Deliveries" section
2. Make a test commit and push
3. Check "Recent Deliveries" - you should see a delivery with status 200 (success)
4. Check Jenkins - a new build should appear automatically

### 4. Test It

1. Make a small change (e.g., update a comment)
2. Commit and push:
   ```bash
   git add .
   git commit -m "Test webhook"
   git push origin main
   ```
3. Within seconds, check Jenkins dashboard - a new build should start automatically!

## Troubleshooting

### Webhook not triggering builds?

1. **Check webhook delivery in Olympus:**
   - Go to repository → Settings → Webhooks
   - Click on your webhook
   - Check "Recent Deliveries" - look for errors

2. **Check Jenkins logs:**
   ```bash
   docker-compose logs jenkins | grep -i webhook
   ```

3. **Verify webhook URL:**
   - Must be accessible from Olympus servers
   - Format: `http://your-jenkins-host:8085/github-webhook/`
   - Note the trailing slash `/`

4. **Check Jenkins job configuration:**
   - Go to Jenkins → LoadBalancer-build → Configure
   - Under "Build Triggers", "GitHub hook trigger for GITscm polling" should be checked
   - If not checked, check it and save

### Webhook returns 403 or 404?

- **403 Forbidden**: Jenkins might need authentication. Check if Jenkins requires login.
- **404 Not Found**: Webhook URL is wrong. Verify the URL path is `/github-webhook/`

### Builds not starting automatically?

- Verify GitHub plugin is installed: Jenkins → Manage Jenkins → Manage Plugins → Installed → Search "GitHub"
- Check job configuration has webhook trigger enabled
- Restart Jenkins if you just installed the plugin

## Benefits of Webhooks vs Polling

✅ **Webhooks (Current Setup):**
- Instant builds (within seconds of push)
- No wasted resources (only triggers on actual changes)
- Efficient and scalable

❌ **Polling (Removed):**
- Wastes resources checking every 5 minutes
- Delayed builds (up to 5 minute wait)
- Unnecessary load on both Jenkins and Git server

## Current Configuration

- **Webhook Endpoint**: `/github-webhook/`
- **Trigger**: Push events to `main` branch
- **Polling**: Disabled (removed)
- **Automatic**: Yes - builds trigger on every push

