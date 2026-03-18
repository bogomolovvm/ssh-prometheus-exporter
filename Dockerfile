FROM ubuntu:22.04

RUN apt-get update && apt-get install -y \
    openssh-server \
    procps \
    sysstat \
    openssl \
    && mkdir /var/run/sshd

RUN useradd -m -s /bin/bash testuser && \
    usermod -p "$(openssl passwd -6 'testpassword')" testuser

RUN sed -i 's/#PasswordAuthentication yes/PasswordAuthentication yes/' /etc/ssh/sshd_config && \
    sed -i 's/UsePAM yes/UsePAM no/' /etc/ssh/sshd_config

EXPOSE 22
CMD ["/usr/sbin/sshd", "-D"]
