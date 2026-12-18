package com.cinebook.cinema;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class MovieService {
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_SEARCH_LENGTH = 200;

    private final MovieRepository movies;

    public MovieService(MovieRepository movies) {
        this.movies = movies;
    }

    public List<CinemaDtos.GenreResponse> listGenres() {
        return movies.findAllGenres();
    }

    public CinemaDtos.PagedResponse<CinemaDtos.MovieResponse> listMovies(
            int page, int size, String search, String status) {
        if (page < 0) {
            throw CinemaErrors.validation("Page index must be zero or positive.");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw CinemaErrors.validation("Page size must be between 1 and 100.");
        }
        String pattern = toLikePattern(search);
        Boolean activeFilter = parseOptionalStatusFilter(status);

        long total = movies.countMovies(pattern, activeFilter);
        int totalPages = total == 0 ? 0 : Math.toIntExact((total + size - 1) / size);
        long offset = (long) page * size;
        if (total == 0 || offset >= total) {
            return new CinemaDtos.PagedResponse<>(List.of(), page, size, total, totalPages);
        }

        List<MovieRepository.MovieRow> rows = movies.findMoviesPage(pattern, activeFilter, offset, size);
        List<Integer> ids = rows.stream().map(MovieRepository.MovieRow::movieId).toList();
        Map<Integer, List<String>> genresByMovie = movies.findGenreNamesByMovieIds(ids);

        List<CinemaDtos.MovieResponse> items = rows.stream()
                .map(row -> toResponse(row, genresByMovie.getOrDefault(row.movieId(), List.of())))
                .toList();
        return new CinemaDtos.PagedResponse<>(items, page, size, total, totalPages);
    }

    public CinemaDtos.MovieResponse getMovie(int movieId) {
        requirePositiveId(movieId, "movieId");
        MovieRepository.MovieRow row = movies.findMovieById(movieId)
                .orElseThrow(() -> CinemaErrors.notFound("MOVIE_NOT_FOUND", "Movie not found."));
        List<String> genres = movies.findGenreNamesByMovieIds(List.of(movieId))
                .getOrDefault(movieId, List.of());
        return toResponse(row, genres);
    }

    @Transactional
    public CinemaDtos.MovieResponse createMovie(CinemaDtos.MovieWriteRequest input) {
        validateReleaseDate(input.releaseDate());
        List<Integer> distinctGenreIds = validateGenreIds(input.genreIds());
        int movieId = movies.insertMovie(input.title(), input.durationMinutes(), input.releaseDate());
        movies.insertMovieGenres(movieId, distinctGenreIds);
        return getMovie(movieId);
    }

    @Transactional
    public CinemaDtos.MovieResponse updateMovie(int movieId, CinemaDtos.MovieWriteRequest input) {
        requirePositiveId(movieId, "movieId");
        validateReleaseDate(input.releaseDate());
        List<Integer> distinctGenreIds = validateGenreIds(input.genreIds());
        int updated = movies.updateMovie(movieId, input.title(), input.durationMinutes(), input.releaseDate());
        if (updated == 0) {
            throw CinemaErrors.notFound("MOVIE_NOT_FOUND", "Movie not found.");
        }
        movies.deleteMovieGenres(movieId);
        movies.insertMovieGenres(movieId, distinctGenreIds);
        return getMovie(movieId);
    }

    @Transactional
    public CinemaDtos.MovieResponse updateMovieStatus(int movieId, CinemaDtos.MovieStatusRequest input) {
        requirePositiveId(movieId, "movieId");
        boolean active = parseRequiredStatus(input.status());
        int updated = movies.updateMovieStatus(movieId, active);
        if (updated == 0) {
            throw CinemaErrors.notFound("MOVIE_NOT_FOUND", "Movie not found.");
        }
        return getMovie(movieId);
    }

    private List<Integer> validateGenreIds(List<Integer> genreIds) {
        Set<Integer> unique = new LinkedHashSet<>();
        for (Integer id : genreIds) {
            if (id == null || id <= 0) {
                throw CinemaErrors.validation("Genre IDs must be positive integers.");
            }
            if (!unique.add(id)) {
                throw CinemaErrors.validation("Duplicate genre IDs are not allowed.");
            }
        }
        List<Integer> distinct = List.copyOf(unique);
        int existingCount = movies.countExistingGenres(distinct);
        if (existingCount != distinct.size()) {
            throw CinemaErrors.invalidGenre("One or more genre IDs do not exist.");
        }
        return distinct;
    }

    private static String toLikePattern(String search) {
        if (search == null) {
            return null;
        }
        String trimmed = search.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_SEARCH_LENGTH) {
            throw CinemaErrors.validation("Search query exceeds maximum length of 200 characters.");
        }
        String escaped = trimmed
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_")
                .replace("[", "\\[");
        return "%" + escaped + "%";
    }

    private static Boolean parseOptionalStatusFilter(String status) {
        if (status == null || status.trim().isEmpty()) {
            return null;
        }
        return switch (status.trim()) {
            case "ACTIVE" -> Boolean.TRUE;
            case "INACTIVE" -> Boolean.FALSE;
            default -> throw CinemaErrors.validation("Status filter must be ACTIVE or INACTIVE.");
        };
    }

    private static boolean parseRequiredStatus(String status) {
        return switch (status) {
            case "ACTIVE" -> true;
            case "INACTIVE" -> false;
            default -> throw CinemaErrors.validation("Status must be ACTIVE or INACTIVE.");
        };
    }

    private static void validateReleaseDate(java.time.LocalDate releaseDate) {
        if (releaseDate != null && (releaseDate.getYear() < 1 || releaseDate.getYear() > 9999)) {
            throw CinemaErrors.validation("Release date is outside the supported SQL Server range.");
        }
    }

    private static void requirePositiveId(int id, String name) {
        if (id <= 0) {
            throw CinemaErrors.validation(name + " must be a positive integer.");
        }
    }

    private static CinemaDtos.MovieResponse toResponse(MovieRepository.MovieRow row, List<String> genres) {
        return new CinemaDtos.MovieResponse(
                row.movieId(),
                row.title(),
                row.durationMinutes(),
                row.releaseDate(),
                List.copyOf(genres),
                row.active() ? "ACTIVE" : "INACTIVE");
    }
}
