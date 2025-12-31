#!/bin/bash
# Fix MySQL permissions for clouduser to allow connections from Docker network

# Wait for MySQL to be ready
until mysqladmin ping -h localhost -u root -prootpassword --silent; do
  sleep 1
done

# Fix permissions
mysql -uroot -prootpassword <<EOF
CREATE USER IF NOT EXISTS 'clouduser'@'%' IDENTIFIED BY 'cloudpass';
GRANT ALL PRIVILEGES ON cloudstorage.* TO 'clouduser'@'%';
FLUSH PRIVILEGES;
EOF

echo "MySQL permissions fixed for clouduser@%"

