# Nodos periféricos (Balanzas + Tracking) en un solo contenedor, para correrlos fuera de Elastic Cloud
# en una PaaS gratuita (Render), como pide la letra. Se construye desde la raíz del repositorio:
#   docker build -f docker/nodos-render/Dockerfile .
# - Balanzas: WildFly con balanzas.war, escucha en $PORT (Render lo define; 8080 si no está).
# - Tracking: proceso Java en segundo plano que envía posiciones al central.
# Ver docs/despliegue-elastic-cloud.md, sección "Nodos periféricos en Render".

ARG MAVEN_IMAGE=maven:3.9-eclipse-temurin-24
ARG WILDFLY_IMAGE=quay.io/wildfly/wildfly:41.0.0.Final-jdk25

FROM ${MAVEN_IMAGE} AS build
WORKDIR /src
COPY pom.xml .
COPY carga-api/pom.xml     carga-api/
COPY carga-ejb/pom.xml     carga-ejb/
COPY carga-web/pom.xml     carga-web/
COPY carga-ear/pom.xml     carga-ear/
COPY simulador-pdi/pom.xml simulador-pdi/
COPY nodo-balanzas/pom.xml nodo-balanzas/
COPY nodo-tracking/pom.xml nodo-tracking/
COPY carga-generador/pom.xml carga-generador/
RUN mvn -B -ntp -pl nodo-balanzas,nodo-tracking -am dependency:go-offline || true
COPY . .
RUN mvn -B -ntp -pl nodo-balanzas,nodo-tracking -am clean package -DskipTests

FROM ${WILDFLY_IMAGE}
ENV JBOSS_HOME=/opt/jboss/wildfly
USER root
COPY --from=build /src/nodo-balanzas/target/balanzas.war $JBOSS_HOME/standalone/deployments/
COPY --from=build /src/nodo-tracking/target/nodo-tracking.jar /opt/nodos/nodo-tracking.jar
COPY docker/nodos-render/iniciar.sh /opt/nodos/iniciar.sh
RUN chmod 755 /opt/nodos/iniciar.sh \
 && chgrp -R 0 $JBOSS_HOME /opt/nodos && chmod -R g=u $JBOSS_HOME /opt/nodos
USER jboss

# El plan gratuito tiene 512 MB para los dos procesos: WildFly ~350 MB y Tracking ~100 MB.
ENV JAVA_OPTS="-Xms32m -Xmx160m -XX:MaxMetaspaceSize=140m -XX:ReservedCodeCacheSize=48m \
-XX:TieredStopAtLevel=1 -Xss512k -XX:+UseSerialGC -Djava.net.preferIPv4Stack=true -Djava.awt.headless=true"

EXPOSE 8080
CMD ["/opt/nodos/iniciar.sh"]
