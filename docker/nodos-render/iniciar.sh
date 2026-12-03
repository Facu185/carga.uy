#!/bin/sh
# Arranca los dos nodos periféricos en el mismo contenedor. Cada nodo lee su token de NODO_TOKEN,
# así que a cada proceso se le pasa el suyo:
#   NODO_BALANZAS_TOKEN  -> Balanzas (el central lo manda en X-Nodo-Token al consultar pesadas)
#   NODO_TRACKING_TOKEN  -> Tracking (lo manda al central al enviar posiciones)
#   CENTRAL_INGESTA_URL  -> URL pública de la ingesta del central
#   PORT                 -> puerto donde escucha Balanzas (Render lo define; 8080 por defecto)

if [ -n "$NODO_TRACKING_TOKEN" ] && [ -n "$CENTRAL_INGESTA_URL" ]; then
  (
    while true; do
      NODO_TOKEN="$NODO_TRACKING_TOKEN" java -Xmx48m -XX:MaxMetaspaceSize=48m -Xss256k \
        -XX:TieredStopAtLevel=1 -XX:+UseSerialGC -jar /opt/nodos/nodo-tracking.jar
      echo "nodo-tracking terminó; se reinicia en 10 s"
      sleep 10
    done
  ) &
else
  echo "Tracking no arranca: faltan NODO_TRACKING_TOKEN o CENTRAL_INGESTA_URL"
fi

if [ -z "$NODO_BALANZAS_TOKEN" ]; then
  echo "Falta NODO_BALANZAS_TOKEN: Balanzas va a rechazar todas las consultas"
fi
export NODO_TOKEN="$NODO_BALANZAS_TOKEN"
exec "$JBOSS_HOME/bin/standalone.sh" -b 0.0.0.0 -Djboss.http.port="${PORT:-8080}"
