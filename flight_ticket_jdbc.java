package javaapplication1;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Scanner;

public class JavaApplication1 {

    // Database connection credentials
    private static final String DB_URL = "jdbc:mysql://localhost:3306/flight_booking_db";
    private static final String DB_USER = "root";
    private static final String DB_PASSWORD = "12345"; 

    public static void main(String[] args) {
        Scanner scanner = new Scanner(System.in);

        try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD)) {
            System.out.println("Connected to the Flight Booking Database successfully!\n");

            while (true) {
                System.out.println("========== FLIGHT BOOKING SYSTEM ==========");
                System.out.println("1. View Available Flights");
                System.out.println("2. Book a Ticket");
                System.out.println("3. View Bookings");
                System.out.println("4. Cancel a Booking");
                System.out.println("5. Exit");
                System.out.print("Enter your choice (1-5): ");

                int choice = -1;
                if (scanner.hasNextInt()) {
                    choice = scanner.nextInt();
                    scanner.nextLine(); // consume newline
                } else {
                    scanner.nextLine();
                    System.out.println("Invalid input. Please enter a number between 1 and 5.\n");
                    continue;
                }

                switch (choice) {
                    case 1:
                        viewAvailableFlights(conn);
                        break;
                    case 2:
                        bookTicket(conn, scanner);
                        break;
                    case 3:
                        viewBookings(conn, scanner);
                        break;
                    case 4:
                        cancelBooking(conn, scanner);
                        break;
                    case 5:
                        System.out.println("Exiting system. Goodbye!");
                        return;
                    default:
                        System.out.println("Invalid choice. Please try again.\n");
                }
            }

        } catch (SQLException e) {
            System.err.println("Database connection error: " + e.getMessage());
        }
    }

    // 1. View all flights with available seats > 0
    private static void viewAvailableFlights(Connection conn) {
        String sql = "SELECT * FROM flights WHERE available_seats > 0";
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {

            System.out.println("\n-------------------------------- AVAILABLE FLIGHTS --------------------------------");
            System.out.printf("%-10s %-12s %-15s %-15s %-20s %-15s%n", 
                              "Flight ID", "Flight No", "Origin", "Destination", "Departure", "Seats Available");
            System.out.println("-----------------------------------------------------------------------------------");

            boolean found = false;
            while (rs.next()) {
                found = true;
                System.out.printf("%-10d %-12s %-15s %-15s %-20s %-15d%n",
                        rs.getInt("flight_id"),
                        rs.getString("flight_number"),
                        rs.getString("origin"),
                        rs.getString("destination"),
                        rs.getString("departure_time"),
                        rs.getInt("available_seats"));
            }

            if (!found) {
                System.out.println("No flights available with open seats.");
            }
            System.out.println("-----------------------------------------------------------------------------------\n");

        } catch (SQLException e) {
            System.err.println("Error fetching flights: " + e.getMessage());
        }
    }

    // 2. Book a ticket and decrement available seats using a transaction
    private static void bookTicket(Connection conn, Scanner scanner) {
        System.out.print("\nEnter Passenger Name: ");
        String passengerName = scanner.nextLine().trim();

        System.out.print("Enter Flight ID to Book: ");
        if (!scanner.hasNextInt()) {
            System.out.println("Invalid Flight ID format.\n");
            scanner.nextLine();
            return;
        }
        int flightId = scanner.nextInt();
        scanner.nextLine(); // consume newline

        String checkSeatSql = "SELECT available_seats FROM flights WHERE flight_id = ?";
        String insertBookingSql = "INSERT INTO bookings (passenger_name, flight_id, status) VALUES (?, ?, 'CONFIRMED')";
        String updateSeatsSql = "UPDATE flights SET available_seats = available_seats - 1 WHERE flight_id = ?";

        try {
            conn.setAutoCommit(false); // Begin transaction

            // Step A: Check if flight exists and has seats
            try (PreparedStatement checkStmt = conn.prepareStatement(checkSeatSql)) {
                checkStmt.setInt(1, flightId);
                ResultSet rs = checkStmt.executeQuery();

                if (!rs.next()) {
                    System.out.println("Flight ID not found.\n");
                    conn.rollback();
                    return;
                }

                int availableSeats = rs.getInt("available_seats");
                if (availableSeats <= 0) {
                    System.out.println("Sorry, no seats available for this flight.\n");
                    conn.rollback();
                    return;
                }
            }

            // Step B: Insert booking record
            int generatedBookingId = -1;
            try (PreparedStatement insertStmt = conn.prepareStatement(insertBookingSql, Statement.RETURN_GENERATED_KEYS)) {
                insertStmt.setString(1, passengerName);
                insertStmt.setInt(2, flightId);
                insertStmt.executeUpdate();

                ResultSet generatedKeys = insertStmt.getGeneratedKeys();
                if (generatedKeys.next()) {
                    generatedBookingId = generatedKeys.getInt(1);
                }
            }

            // Step C: Decrement seats in flights table
            try (PreparedStatement updateStmt = conn.prepareStatement(updateSeatsSql)) {
                updateStmt.setInt(1, flightId);
                updateStmt.executeUpdate();
            }

            conn.commit(); // Commit transaction
            System.out.println("\nBooking Confirmed! Your Booking ID is: " + generatedBookingId + "\n");

        } catch (SQLException e) {
            try {
                conn.rollback();
            } catch (SQLException ex) {
                System.err.println("Rollback failed: " + ex.getMessage());
            }
            System.err.println("Booking failed: " + e.getMessage());
        } finally {
            try {
                conn.setAutoCommit(true);
            } catch (SQLException e) {
                System.err.println("AutoCommit reset failed: " + e.getMessage());
            }
        }
    }

    // 3. View bookings by passenger name or view all
    private static void viewBookings(Connection conn, Scanner scanner) {
        System.out.print("\nEnter Passenger Name to search (leave blank to view all): ");
        String name = scanner.nextLine().trim();

        String sql = "SELECT b.booking_id, b.passenger_name, f.flight_number, f.origin, f.destination, b.status, b.booking_date " +
                     "FROM bookings b JOIN flights f ON b.flight_id = f.flight_id ";

        if (!name.isEmpty()) {
            sql += "WHERE b.passenger_name LIKE ? ";
        }
        sql += "ORDER BY b.booking_id DESC";

        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            if (!name.isEmpty()) {
                stmt.setString(1, "%" + name + "%");
            }

            ResultSet rs = stmt.executeQuery();

            System.out.println("\n------------------------------------ BOOKING RECORDS ------------------------------------");
            System.out.printf("%-12s %-20s %-12s %-12s %-12s %-12s %-20s%n",
                    "Booking ID", "Passenger", "Flight No", "Origin", "Destination", "Status", "Date Booked");
            System.out.println("-----------------------------------------------------------------------------------------");

            boolean found = false;
            while (rs.next()) {
                found = true;
                System.out.printf("%-12d %-20s %-12s %-12s %-12s %-12s %-20s%n",
                        rs.getInt("booking_id"),
                        rs.getString("passenger_name"),
                        rs.getString("flight_number"),
                        rs.getString("origin"),
                        rs.getString("destination"),
                        rs.getString("status"),
                        rs.getString("booking_date"));
            }

            if (!found) {
                System.out.println("No booking records found.");
            }
            System.out.println("-----------------------------------------------------------------------------------------\n");

        } catch (SQLException e) {
            System.err.println("Error fetching bookings: " + e.getMessage());
        }
    }

    // 4. Cancel booking and restore available seats using a transaction
    private static void cancelBooking(Connection conn, Scanner scanner) {
        System.out.print("\nEnter Booking ID to cancel: ");
        if (!scanner.hasNextInt()) {
            System.out.println("Invalid Booking ID format.\n");
            scanner.nextLine();
            return;
        }
        int bookingId = scanner.nextInt();
        scanner.nextLine(); // consume newline

        String checkBookingSql = "SELECT flight_id, status FROM bookings WHERE booking_id = ?";
        String updateBookingSql = "UPDATE bookings SET status = 'CANCELLED' WHERE booking_id = ?";
        String restoreSeatSql = "UPDATE flights SET available_seats = available_seats + 1 WHERE flight_id = ?";

        try {
            conn.setAutoCommit(false); // Begin transaction

            int flightId = -1;
            String currentStatus = "";

            // Step A: Find the booking
            try (PreparedStatement checkStmt = conn.prepareStatement(checkBookingSql)) {
                checkStmt.setInt(1, bookingId);
                ResultSet rs = checkStmt.executeQuery();

                if (!rs.next()) {
                    System.out.println("Booking ID not found.\n");
                    conn.rollback();
                    return;
                }

                flightId = rs.getInt("flight_id");
                currentStatus = rs.getString("status");
            }

            if ("CANCELLED".equalsIgnoreCase(currentStatus)) {
                System.out.println("This booking has already been cancelled.\n");
                conn.rollback();
                return;
            }

            // Step B: Set booking status to CANCELLED
            try (PreparedStatement updateBookingStmt = conn.prepareStatement(updateBookingSql)) {
                updateBookingStmt.setInt(1, bookingId);
                updateBookingStmt.executeUpdate();
            }

            // Step C: Increment seats in flights table
            try (PreparedStatement restoreSeatStmt = conn.prepareStatement(restoreSeatSql)) {
                restoreSeatStmt.setInt(1, flightId);
                restoreSeatStmt.executeUpdate();
            }

            conn.commit(); // Commit transaction
            System.out.println("\nBooking ID " + bookingId + " has been cancelled successfully. Seat restored!\n");

        } catch (SQLException e) {
            try {
                conn.rollback();
            } catch (SQLException ex) {
                System.err.println("Rollback failed: " + ex.getMessage());
            }
            System.err.println("Cancellation failed: " + e.getMessage());
        } finally {
            try {
                conn.setAutoCommit(true);
            } catch (SQLException e) {
                System.err.println("AutoCommit reset failed: " + e.getMessage());
            }
        }
    }
}
