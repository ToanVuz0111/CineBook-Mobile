package com.cinebook.cinema;

import com.cinebook.auth.CineBookPrincipal;
import com.cinebook.auth.Role;
import com.cinebook.repository.AccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class MovieApiTests {
    @Autowired WebApplicationContext context;
    @MockitoBean MovieRepository movies;
    @MockitoBean AccountRepository accounts;
    @MockitoBean DataSource dataSource;
    Connection connection;
    MockMvc mvc;

    @BeforeEach
    void setup() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        when(accounts.isActive(anyInt())).thenReturn(true);
    }

    private RequestPostProcessor asRole(int userId, String username, Role role) {
        var principal = new CineBookPrincipal(userId, username, "hash", true, List.of(role));
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                principal, null, principal.getAuthorities()));
    }

    @Test
    void publicListGenresAndPaginatedMoviesWithSearch() throws Exception {
        when(movies.findAllGenres()).thenReturn(List.of(
                new CinemaDtos.GenreResponse(1, "Action"),
                new CinemaDtos.GenreResponse(2, "Adventure"),
                new CinemaDtos.GenreResponse(6, "Science Fiction")));

        mvc.perform(get("/api/genres"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[2].genreName").value("Science Fiction"));

        var row = new MovieRepository.MovieRow(1, "Interstellar", 169, LocalDate.of(2014, 11, 7), true);
        when(movies.countMovies("%100\\%\\_Inter%", Boolean.TRUE)).thenReturn(1L);
        when(movies.findMoviesPage("%100\\%\\_Inter%", Boolean.TRUE, 0L, 20)).thenReturn(List.of(row));
        when(movies.findGenreNamesByMovieIds(List.of(1))).thenReturn(Map.of(1, List.of("Adventure", "Science Fiction")));

        mvc.perform(get("/api/movies").param("search", "100%_Inter").param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.items[0].movieId").value(1))
                .andExpect(jsonPath("$.items[0].title").value("Interstellar"))
                .andExpect(jsonPath("$.items[0].durationMinutes").value(169))
                .andExpect(jsonPath("$.items[0].releaseDate").value("2014-11-07"))
                .andExpect(jsonPath("$.items[0].genres[0]").value("Adventure"))
                .andExpect(jsonPath("$.items[0].status").value("ACTIVE"));
    }

    @Test
    void handlesVeryLargePageWithoutIntegerOverflow() throws Exception {
        when(movies.countMovies(null, null)).thenReturn(9L);

        for (int largePage : List.of(100_000_000, Integer.MAX_VALUE)) {
            mvc.perform(get("/api/movies").param("page", String.valueOf(largePage)).param("size", "100"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(0))
                    .andExpect(jsonPath("$.page").value(largePage))
                    .andExpect(jsonPath("$.size").value(100))
                    .andExpect(jsonPath("$.totalElements").value(9))
                    .andExpect(jsonPath("$.totalPages").value(1));
        }

        verify(movies, never()).findMoviesPage(any(), any(), anyLong(), anyInt());
    }

    @Test
    void rejectsInvalidPaginationAndStatusFilter() throws Exception {
        mvc.perform(get("/api/movies").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mvc.perform(get("/api/movies").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mvc.perform(get("/api/movies").param("status", "DELETED"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void publicMovieDetailReturnsMovieOrNotFound() throws Exception {
        var row = new MovieRepository.MovieRow(1, "Interstellar", 169, LocalDate.of(2014, 11, 7), true);
        when(movies.findMovieById(1)).thenReturn(Optional.of(row));
        when(movies.findGenreNamesByMovieIds(List.of(1))).thenReturn(Map.of(1, List.of("Science Fiction")));
        when(movies.findMovieById(999)).thenReturn(Optional.empty());

        mvc.perform(get("/api/movies/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.movieId").value(1))
                .andExpect(jsonPath("$.genres[0]").value("Science Fiction"));

        mvc.perform(get("/api/movies/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MOVIE_NOT_FOUND"));
    }

    @Test
    void adminCreatesMovieWithMultipleGenresAtomically() throws Exception {
        var created = new MovieRepository.MovieRow(10, "Arrival", 116, LocalDate.of(2016, 11, 11), true);
        when(movies.countExistingGenres(List.of(5, 6))).thenReturn(2);
        when(movies.insertMovie("Arrival", 116, LocalDate.of(2016, 11, 11))).thenReturn(10);
        when(movies.findMovieById(10)).thenReturn(Optional.of(created));
        when(movies.findGenreNamesByMovieIds(List.of(10))).thenReturn(Map.of(10, List.of("Drama", "Science Fiction")));

        String body = """
                {"title":" Arrival ","durationMinutes":116,"releaseDate":"2016-11-11","genreIds":[5,6]}
                """;
        mvc.perform(post("/api/movies").with(asRole(1, "admin", Role.ADMIN)).with(csrf())
                        .contentType("application/json").content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.movieId").value(10))
                .andExpect(jsonPath("$.title").value("Arrival"))
                .andExpect(jsonPath("$.genres.length()").value(2))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        verify(movies).insertMovieGenres(10, List.of(5, 6));
        verify(connection).commit();
    }

    @Test
    void rejectsInvalidMovieDurationDuplicateOrMissingGenres() throws Exception {
        var admin = asRole(1, "admin", Role.ADMIN);

        String zeroDuration = """
                {"title":"Bad","durationMinutes":0,"genreIds":[1]}
                """;
        mvc.perform(post("/api/movies").with(admin).with(csrf())
                        .contentType("application/json").content(zeroDuration))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        String duplicateGenres = """
                {"title":"Dup","durationMinutes":100,"genreIds":[1,1]}
                """;
        mvc.perform(post("/api/movies").with(admin).with(csrf())
                        .contentType("application/json").content(duplicateGenres))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        when(movies.countExistingGenres(List.of(1, 999))).thenReturn(1);
        String missingGenre = """
                {"title":"MissingGenre","durationMinutes":100,"genreIds":[1,999]}
                """;
        mvc.perform(post("/api/movies").with(admin).with(csrf())
                        .contentType("application/json").content(missingGenre))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_GENRE"));

        verify(movies, never()).insertMovie(anyString(), anyInt(), any());
    }

    @Test
    void updateMovieReplacesGenresAndRollsBackOnGenreWriteFailure() throws Exception {
        var admin = asRole(1, "admin", Role.ADMIN);
        var updated = new MovieRepository.MovieRow(1, "Interstellar IMAX", 170, LocalDate.of(2014, 11, 7), true);
        when(movies.countExistingGenres(List.of(2, 6))).thenReturn(2);
        when(movies.updateMovie(1, "Interstellar IMAX", 170, LocalDate.of(2014, 11, 7))).thenReturn(1);
        when(movies.findMovieById(1)).thenReturn(Optional.of(updated));
        when(movies.findGenreNamesByMovieIds(List.of(1))).thenReturn(Map.of(1, List.of("Adventure", "Science Fiction")));

        String body = """
                {"title":"Interstellar IMAX","durationMinutes":170,"releaseDate":"2014-11-07","genreIds":[2,6]}
                """;
        mvc.perform(put("/api/movies/1").with(admin).with(csrf())
                        .contentType("application/json").content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Interstellar IMAX"))
                .andExpect(jsonPath("$.durationMinutes").value(170));

        verify(movies).deleteMovieGenres(1);
        verify(movies).insertMovieGenres(1, List.of(2, 6));
        verify(connection).commit();

        doThrow(new DataAccessResourceFailureException("db fail")).when(movies).insertMovieGenres(1, List.of(2, 6));
        mvc.perform(put("/api/movies/1").with(admin).with(csrf())
                        .contentType("application/json").content(body))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
        verify(connection).rollback();
    }

    @Test
    void patchMovieStatusAndEnforceAdminRole() throws Exception {
        var admin = asRole(1, "admin", Role.ADMIN);
        var staff = asRole(2, "staff01", Role.STAFF);
        var customer = asRole(3, "customer01", Role.CUSTOMER);

        var inactive = new MovieRepository.MovieRow(1, "Interstellar", 169, LocalDate.of(2014, 11, 7), false);
        when(movies.updateMovieStatus(1, false)).thenReturn(1);
        when(movies.findMovieById(1)).thenReturn(Optional.of(inactive));
        when(movies.findGenreNamesByMovieIds(List.of(1))).thenReturn(Map.of(1, List.of("Science Fiction")));

        mvc.perform(patch("/api/movies/1/status").with(admin).with(csrf())
                        .contentType("application/json").content("{\"status\":\"INACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INACTIVE"));

        mvc.perform(patch("/api/movies/1/status").with(admin).with(csrf())
                        .contentType("application/json").content("{\"status\":\"ARCHIVED\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mvc.perform(post("/api/movies").with(staff).with(csrf())
                        .contentType("application/json")
                        .content("{\"title\":\"T\",\"durationMinutes\":90,\"genreIds\":[1]}"))
                .andExpect(status().isForbidden());

        mvc.perform(patch("/api/movies/1/status").with(customer).with(csrf())
                        .contentType("application/json").content("{\"status\":\"INACTIVE\"}"))
                .andExpect(status().isForbidden());

        mvc.perform(patch("/api/movies/1/status").with(admin)
                        .contentType("application/json").content("{\"status\":\"INACTIVE\"}"))
                .andExpect(status().isForbidden());
    }
}
