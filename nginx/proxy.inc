# En-têtes transmis aux applications (inclus dans chaque location de proxy).
proxy_http_version 1.1;
proxy_set_header Host $host;
proxy_set_header X-Real-IP $remote_addr;
proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
proxy_set_header X-Forwarded-Proto $schema_public;
proxy_set_header X-Forwarded-Host $host;
proxy_set_header Connection "";
