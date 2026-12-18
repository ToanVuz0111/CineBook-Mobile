package com.cinebook.cinema;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class MovieRepository {
    public record MovieRow(int movieId, String title, int durationMinutes, LocalDate releaseDate, boolean active) {}

    private final JdbcTemplate jdbc;

    public MovieRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<CinemaDtos.GenreResponse> findAllGenres() {
        return jdbc.query("""
                SELECT GenreId, GenreName
                FROM dbo.Genres
                ORDER BY GenreName ASC, GenreId ASC
                """, (rs, rowNum) -> new CinemaDtos.GenreResponse(
                rs.getInt("GenreId"),
                rs.getString("GenreName")));
    }

    public int countExistingGenres(List<Integer> genreIds) {
        if (genreIds.isEmpty()) {
            return 0;
        }
        String placeholders = String.join(", ", Collections.nCopies(genreIds.size(), "?"));
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.Genres WHERE GenreId IN (" + placeholders + ")",
                Integer.class,
                genreIds.toArray());
        return count == null ? 0 : count;
    }

    public long countMovies(String escapedSearchPattern, Boolean activeFilter) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM dbo.Movies m WHERE 1 = 1");
        List<Object> params = new ArrayList<>();
        appendFilters(sql, params, escapedSearchPattern, activeFilter);
        Long total = jdbc.queryForObject(sql.toString(), Long.class, params.toArray());
        return total == null ? 0L : total;
    }

    public List<MovieRow> findMoviesPage(String escapedSearchPattern, Boolean activeFilter, long offset, int limit) {
        StringBuilder sql = new StringBuilder("""
                SELECT m.MovieId, m.Title, m.DurationMinutes, m.ReleaseDate, m.IsActive
                FROM dbo.Movies m
                WHERE 1 = 1
                """);
        List<Object> params = new ArrayList<>();
        appendFilters(sql, params, escapedSearchPattern, activeFilter);
        sql.append(" ORDER BY m.MovieId ASC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY");
        params.add(offset);
        params.add(limit);

        return jdbc.query(sql.toString(), (rs, rowNum) -> mapMovieRow(rs), params.toArray());
    }

    public Optional<MovieRow> findMovieById(int movieId) {
        List<MovieRow> rows = jdbc.query("""
                SELECT MovieId, Title, DurationMinutes, ReleaseDate, IsActive
                FROM dbo.Movies
                WHERE MovieId = ?
                """, (rs, rowNum) -> mapMovieRow(rs), movieId);
        return rows.stream().findFirst();
    }

    public Map<Integer, List<String>> findGenreNamesByMovieIds(List<Integer> movieIds) {
        Map<Integer, List<String>> map = new LinkedHashMap<>();
        if (movieIds.isEmpty()) {
            return map;
        }
        for (Integer id : movieIds) {
            map.put(id, new ArrayList<>());
        }
        String placeholders = String.join(", ", Collections.nCopies(movieIds.size(), "?"));
        jdbc.query("""
                SELECT mg.MovieId, g.GenreName
                FROM dbo.MovieGenres mg
                JOIN dbo.Genres g ON g.GenreId = mg.GenreId
                WHERE mg.MovieId IN (""" + placeholders + """
                )
                ORDER BY mg.MovieId ASC, g.GenreName ASC, g.GenreId ASC
                """, rs -> {
            int movieId = rs.getInt("MovieId");
            map.computeIfAbsent(movieId, ignored -> new ArrayList<>()).add(rs.getString("GenreName"));
        }, movieIds.toArray());
        return map;
    }

    public int insertMovie(String title, int durationMinutes, LocalDate releaseDate) {
        Integer id = jdbc.queryForObject("""
                INSERT INTO dbo.Movies (Title, DurationMinutes, ReleaseDate, IsActive)
                OUTPUT INSERTED.MovieId
                VALUES (?, ?, ?, 1)
                """, Integer.class, title, durationMinutes, releaseDate == null ? null : Date.valueOf(releaseDate));
        if (id == null) {
            throw new IllegalStateException("Failed to retrieve generated MovieId.");
        }
        return id;
    }

    public int updateMovie(int movieId, String title, int durationMinutes, LocalDate releaseDate) {
        return jdbc.update("""
                UPDATE dbo.Movies
                SET Title = ?, DurationMinutes = ?, ReleaseDate = ?
                WHERE MovieId = ?
                """, title, durationMinutes, releaseDate == null ? null : Date.valueOf(releaseDate), movieId);
    }

    public int updateMovieStatus(int movieId, boolean active) {
        return jdbc.update("""
                UPDATE dbo.Movies
                SET IsActive = ?
                WHERE MovieId = ?
                """, active, movieId);
    }

    public void deleteMovieGenres(int movieId) {
        jdbc.update("DELETE FROM dbo.MovieGenres WHERE MovieId = ?", movieId);
    }

    public void insertMovieGenres(int movieId, List<Integer> genreIds) {
        List<Object[]> batchArgs = genreIds.stream()
                .map(genreId -> new Object[]{movieId, genreId})
                .toList();
        jdbc.batchUpdate("INSERT INTO dbo.MovieGenres (MovieId, GenreId) VALUES (?, ?)", batchArgs);
    }

    private void appendFilters(StringBuilder sql, List<Object> params,
                               String escapedSearchPattern, Boolean activeFilter) {
        if (escapedSearchPattern != null) {
            sql.append(" AND m.Title LIKE ? ESCAPE '\\'");
            params.add(escapedSearchPattern);
        }
        if (activeFilter != null) {
            sql.append(" AND m.IsActive = ?");
            params.add(activeFilter);
        }
    }

    private MovieRow mapMovieRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        Date sqlDate = rs.getDate("ReleaseDate");
        return new MovieRow(
                rs.getInt("MovieId"),
                rs.getString("Title"),
                rs.getInt("DurationMinutes"),
                sqlDate == null ? null : sqlDate.toLocalDate(),
                rs.getBoolean("IsActive"));
    }
}
