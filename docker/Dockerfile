# Build with the repository root as the context (as .github/workflows/trigger_docker_build.yml does):
#   docker build --build-arg GP_INSTALLER=<url of GPserver.bin> -f docker/Dockerfile -t genepattern/genepattern-server:test .
FROM docker:19.03.8-dind AS gp

RUN mkdir /testing

RUN apk update && \
    apk upgrade && \  
    apk -v --update add \
        curl \
        bash \
        python \
        py-pip \
        groff \
        less \
        mailcap \
        doas \
        && \
    apk -v --purge del py-pip && \
    rm /var/cache/apk/* 

RUN apk update && apk add openjdk8-jre && rm -rf /var/lib/apt/lists/*

# add aws cli
RUN apk add --no-cache \
        python3 \
        py3-pip \
    && pip3 install --upgrade pip \
    && pip3 install --no-cache-dir \
        awscli  boto3 \
    && rm -rf /var/cache/apk/*

RUN alias python=/usr/bin/python3

RUN aws --version

RUN adduser gpserver -u 501 -s /bin/bash -D

RUN mkdir -p  /gpinstall && \
    chmod a+rwx /gpinstall 

USER gpserver
RUN aws configure set default.region us-east-1
USER root

COPY ./* /gpinstall/

# installer is passed in, set defaults for gpserver user
ARG GP_INSTALLER
# optional: the installer's sha256 (sha256sum GPserver.bin); the build stops if it doesn't match
ARG GP_INSTALLER_SHA256=

# curl checks the server's certificate (wget --no-check-certificate did not)
RUN    set -eu; cd /gpinstall  && \
    echo getting installer from $GP_INSTALLER && \
    curl -fsSL -H 'Accept: application/octet-stream' -o GPserver.bin "$GP_INSTALLER" && \
    if [ -n "$GP_INSTALLER_SHA256" ]; then echo "$GP_INSTALLER_SHA256  GPserver.bin" | sha256sum -c -; fi && \
    sha256sum GPserver.bin && \
    ls -alrt && \
    chmod a+rwx GPserver.bin 

RUN  cd /gpinstall && \
     PATH=$PATH:/gpinstall && \
    ./GPserver.bin -f ./install-gp.properties

# Job containers may run as other users and write job results, so the data folders stay open to
# all, but the server's own code and settings (Tomcat: webapps/gp, conf) are writable only by root,
# so nothing a job runs can replace a page or a jar.
RUN chmod -R a+rwx /opt/genepattern && chmod -R go-w /opt/genepattern/Tomcat
RUN cp /gpinstall/config_custom.yaml /opt/genepattern/resources/config_custom.yaml

RUN mv /usr/bin/python /usr/bin/python2 &&  \
     ln -s /usr/bin/python3 /usr/bin/python 

# Tomcat connector for an HTTPS reverse proxy (e.g. Caddy or nginx terminating TLS on 443).
# Requests the proxy sends to port 8081 make GenePattern build https:// links and redirects on
# port 443, with the host name from the browser's Host header. Port 8080 stays plain HTTP.
# It is only reachable if the container publishes 8081 (or the proxy shares its network).
# Tomcat 5.5: secure="true" would turn on Tomcat's own SSL (and fail without a keystore),
# so only scheme and proxyPort are set.
RUN set -eu; \
    F=/opt/genepattern/Tomcat/conf/server.xml; \
    if ! grep -q 'port="8081"' "$F"; then \
        awk '/<!-- Define a non-SSL HTTP\/1.1 Connector on port 8080 -->/ && !done { \
               print "    <!-- connector for an HTTPS reverse proxy (see docker/Dockerfile) -->"; \
               print "    <Connector port=\"8081\" maxHttpHeaderSize=\"8192\" maxThreads=\"150\" enableLookups=\"false\" acceptCount=\"100\" connectionTimeout=\"20000\" disableUploadTimeout=\"true\" proxyPort=\"443\" scheme=\"https\" />"; \
               done = 1 } { print }' "$F" > /tmp/server.xml; \
        mv /tmp/server.xml "$F"; \
    fi; \
    grep -q 'port="8081"' "$F"

EXPOSE 8080

############################################################
# The Slurm job runner (gp-slurm-queue/), compiled against the installed server's jars.
# Configure it as an executor in config_custom.yaml
# (classname: org.genepattern.server.executor.drm.JobExecutor,
#  jobRunnerClassname: org.genepattern.server.executor.slurm.SlurmJobRunner).
############################################################
FROM gp AS slurm-runner
RUN apk add --no-cache openjdk8
COPY gp-slurm-queue/src /build/src
RUN set -eu; \
    cd /build; \
    JDK=/usr/lib/jvm/java-1.8-openjdk/bin; \
    CP="$(find /opt/genepattern -name '*.jar' | tr '\n' ':')"; \
    mkdir classes; \
    "$JDK/javac" -source 8 -target 8 -nowarn -cp "$CP" -d classes $(find src -name '*.java'); \
    "$JDK/jar" cf gp-slurm-job-runner.jar -C classes .

FROM gp
COPY --from=slurm-runner /build/gp-slurm-job-runner.jar /opt/genepattern/Tomcat/webapps/gp/WEB-INF/lib/gp-slurm-job-runner.jar

         


