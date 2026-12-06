# Noxi Vision's server side in one image: the channel server (Bun) and the Claude Code session
# that answers through it, kept running in tmux by bin/supervisor. See ../HOSTING.md.
#
# Built on the box from /srv/noxivision/release (`noxivision.sh push`). The versions are pinned
# here, so a rebuild on another machine gives the same programs: change them on purpose, then push.
ARG BUN_VERSION=1.4.5
FROM oven/bun:${BUN_VERSION}-debian

# https://code.claude.com/docs/en/setup: `install.sh | bash -s <version>` installs that version.
ARG CLAUDE_CODE_VERSION=2.1.323
# The box user's ids (.env), so ./state on the host stays owned by that user.
ARG UID=1001
ARG GID=1001

RUN apt-get update \
 && apt-get install -y --no-install-recommends tmux curl ca-certificates \
 && rm -rf /var/lib/apt/lists/*

# The base image has a "bun" user; the session runs as its own user with the box user's ids.
RUN set -eux; \
    if getent passwd bun >/dev/null; then userdel bun; fi; \
    if getent group bun >/dev/null; then groupdel bun; fi; \
    groupadd -g "$GID" noxivision; \
    useradd -m -u "$UID" -g "$GID" -s /bin/bash noxivision

# bin/ first on PATH: its `open` is what the channel server calls at startup.
# CLAUDE_CONFIG_DIR: everything Claude Code keeps, .claude.json and the sign-in included, goes in
# this one folder, which is ./state/claude on the host (docs: env-vars).
ENV LANG=C.UTF-8 \
    PATH=/opt/noxivision/bin:/home/noxivision/.local/bin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin \
    CLAUDE_CONFIG_DIR=/home/noxivision/.claude

# Claude Code, installed for the session's user. It lands in ~/.local, which stays in the image:
# only ~/.claude is the state folder.
USER noxivision
WORKDIR /home/noxivision
RUN curl -fsSL https://claude.ai/install.sh | bash -s "${CLAUDE_CODE_VERSION}" \
 && claude --version
# The version is the image's: nothing updates at run time (docs: env-vars). Set after the install,
# because DISABLE_UPDATES also blocks the `claude install` that install.sh runs.
ENV DISABLE_AUTOUPDATER=1 \
    DISABLE_UPDATES=1 \
    DISABLE_INSTALLATION_CHECKS=1

# The channel server and its packages, owned by root: the session can run it, not change it.
USER root
COPY channel/ /opt/noxivision/channel/
RUN cd /opt/noxivision/channel && bun install --frozen-lockfile --production --no-summary

COPY bin/ /opt/noxivision/bin/
# The commit and time of the push (noxivision.sh writes it), shown in the supervisor's log.
COPY RELEASE /opt/noxivision/RELEASE
COPY tmux.conf /etc/tmux.conf
# Managed settings rank above every other settings file, so the session cannot widen them.
COPY claude/managed-settings.json /etc/claude-code/managed-settings.json
COPY claude/mcp.json /opt/noxivision/work/.mcp.json
RUN chmod 755 /opt/noxivision/bin/* \
 && chmod 644 /etc/tmux.conf /etc/claude-code/managed-settings.json /opt/noxivision/work/.mcp.json

USER noxivision
WORKDIR /opt/noxivision/work
ENTRYPOINT ["/opt/noxivision/bin/supervisor"]
