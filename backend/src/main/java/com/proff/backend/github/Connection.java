package com.proff.backend.github;

import jakarta.persistence.*;

@Entity
public class Connection {

    @Id
    long repoId;

    long installation;
    String ownerId;
    String fullName;
    boolean enabled;
    boolean publish;

    protected Connection() {}

    Connection(GitHubClient.Repo repo, String owner, boolean publish) {
        repoId = repo.id();
        fullName = repo.fullName();
        installation = repo.installation();
        ownerId = owner;
        enabled = true;
        this.publish = publish;
    }
}
