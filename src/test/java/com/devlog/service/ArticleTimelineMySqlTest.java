package com.devlog.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** Uses connection-local temporary tables, never changes real articles. */
@EnabledIfEnvironmentVariable(named = "DBTEST_URL", matches = ".+")
class ArticleTimelineMySqlTest {
    @Test void neighboursIncludeEqualTimestampsAndLegacyNullPublicationDates() throws Exception {
        try (Connection connection = DriverManager.getConnection(System.getenv("DBTEST_URL"),
                System.getenv("DBTEST_USER"), System.getenv("DBTEST_PASSWORD"))) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE TEMPORARY TABLE articles (id BIGINT PRIMARY KEY, title VARCHAR(20), slug VARCHAR(20), deleted TINYINT, status VARCHAR(20), published_at DATETIME NULL, created_at DATETIME, sort_at DATETIME GENERATED ALWAYS AS (COALESCE(published_at,created_at)) VIRTUAL)");
                statement.execute("INSERT INTO articles(id,title,slug,deleted,status,published_at,created_at) VALUES " +
                    "(1,'first','first',0,'published',NULL,'2026-01-01')," +
                    "(2,'second','second',0,'published','2026-01-01','2026-01-01')," +
                    "(3,'third','third',0,'published','2026-01-01','2026-01-01')," +
                    "(4,'draft','draft',0,'draft','2026-01-01','2026-01-01')," +
                    "(5,'deleted','deleted',1,'published','2026-01-01','2026-01-01')");
            }
            assertEquals(List.of(1L), neighbours(connection, "selectPrevNeighbour", 2));
            assertEquals(List.of(3L), neighbours(connection, "selectNextNeighbour", 2));
            assertEquals(List.of(), neighbours(connection, "selectPrevNeighbour", 1));
            assertEquals(List.of(), neighbours(connection, "selectNextNeighbour", 3));
        }
    }

    private List<Long> neighbours(Connection connection, String id, long self) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        String sql = null;
        try (var input = getClass().getResourceAsStream("/mapper/ArticleMapper.xml")) {
            var nodes = factory.newDocumentBuilder().parse(input).getElementsByTagName("select");
            for (int i = 0; i < nodes.getLength(); i++) {
                Element node = (Element) nodes.item(i);
                if (id.equals(node.getAttribute("id"))) sql = node.getTextContent();
            }
        }
        assertNotNull(sql);
        // Values below are fixed test fixtures, not request input.
        sql = sql.replace("#{anchor}", "'2026-01-01 00:00:00'").replace("#{selfId}", Long.toString(self));
        List<Long> ids = new ArrayList<>();
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) ids.add(rows.getLong("id"));
        }
        return ids;
    }
}
