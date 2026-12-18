package com.cinebook.cinema;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/rooms")
public class RoomController {
    private final RoomService roomService;

    public RoomController(RoomService roomService) {
        this.roomService = roomService;
    }

    @GetMapping
    public List<CinemaDtos.RoomResponse> listRooms() {
        return roomService.listRooms();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CinemaDtos.RoomResponse createRoom(@Valid @RequestBody CinemaDtos.CreateRoomRequest input) {
        return roomService.createRoom(input);
    }

    @GetMapping("/{id}/seats")
    public CinemaDtos.RoomSeatsResponse listRoomSeats(@PathVariable int id) {
        return roomService.listRoomSeats(id);
    }

    @PostMapping("/{id}/seats")
    @ResponseStatus(HttpStatus.CREATED)
    public CinemaDtos.AddedSeatsResponse addSeats(
            @PathVariable int id,
            @Valid @RequestBody CinemaDtos.AddSeatsRequest input) {
        return roomService.addSeats(id, input);
    }
}
