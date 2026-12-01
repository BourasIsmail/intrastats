# Routes communes aux modes https et http (incluses par nginx/https.conf et nginx/http.conf).

# Ne jamais exposer la supervision ni la documentation de l'API.
location ~ ^/(actuator|swagger-ui|v3/api-docs) {
    return 404;
}

# Connexion : en plus du blocage par identifiant côté application (5 échecs en 15 minutes), 20 requêtes/minute par adresse.
location = /api/auth/login {
    limit_req zone=connexion burst=40 nodelay;
    limit_req_status 429;
    proxy_pass http://api:8080;
    include /etc/nginx/entraide-proxy.inc;
}

# Exports et extractions : générés à la demande, parfois longs (grandes plages de périodes).
location ~ ^/api/statistiques/(export|extraction) {
    proxy_pass http://api:8080;
    include /etc/nginx/entraide-proxy.inc;
    proxy_read_timeout 600s;
    proxy_send_timeout 600s;
    proxy_buffering off;
}

# API Spring Boot (le chemin /api/ est conservé).
location /api/ {
    proxy_pass http://api:8080;
    include /etc/nginx/entraide-proxy.inc;
    proxy_read_timeout 120s;
}

# Interface Next.js
location / {
    proxy_pass http://web:3000;
    include /etc/nginx/entraide-proxy.inc;
}
