package com.proff.backend.github;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface Connections extends JpaRepository<Connection, Long> {
    List<Connection> findByOwnerId(String owner);
}
