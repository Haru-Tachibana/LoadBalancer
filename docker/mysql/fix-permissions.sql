-- Fix MySQL permissions for clouduser to allow connections from any host
GRANT ALL PRIVILEGES ON cloudstorage.* TO 'clouduser'@'%' IDENTIFIED BY 'cloudpass';
FLUSH PRIVILEGES;

