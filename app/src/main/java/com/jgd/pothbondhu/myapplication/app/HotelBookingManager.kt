package com.jgd.pothbondhu.myapplication.app

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query

class HotelBookingManager {

    private val firestore = FirebaseFirestore.getInstance()
    private val auth = FirebaseAuth.getInstance()
    private val TAG = "HotelBookingManager"

    fun saveBooking(
        booking: HotelBooking,
        callback: (success: Boolean, message: String, bookingId: String?) -> Unit
    ) {
        val userId = auth.currentUser?.uid
        if (userId == null) {
            callback(false, "User not logged in", null)
            return
        }

        val data = hashMapOf(
            "bookingId" to "",
            "userId" to userId,
            "userName" to booking.userName,
            "userPhone" to booking.userPhone,
            "hotelId" to booking.hotelId,
            "hotelName" to booking.hotelName,
            "hotelAddress" to booking.hotelAddress,
            "hotelPhone" to booking.hotelPhone,
            "hotelLat" to booking.hotelLat,
            "hotelLon" to booking.hotelLon,
            "checkInDate" to booking.checkInDate,
            "checkOutDate" to booking.checkOutDate,
            "guests" to booking.guests,
            "rooms" to booking.rooms,
            "pricePerNight" to booking.pricePerNight,
            "totalPrice" to booking.totalPrice,
            "specialRequests" to booking.specialRequests,
            "status" to booking.status,
            "bookingTime" to booking.bookingTime
        )

        firestore.collection("hotelBookings").add(data)
            .addOnSuccessListener { doc ->
                doc.update("bookingId", doc.id)
                callback(true, "Booking request submitted successfully!", doc.id)
                Log.d(TAG, "Booking saved: ${doc.id}")
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Failed to save booking", e)
                callback(false, "Failed to save booking: ${e.message}", null)
            }
    }

    fun getUserBookings(callback: (success: Boolean, bookings: List<HotelBooking>) -> Unit) {
        val userId = auth.currentUser?.uid ?: run {
            callback(false, emptyList()); return
        }

        firestore.collection("hotelBookings")
            .whereEqualTo("userId", userId)
            .orderBy("bookingTime", Query.Direction.DESCENDING)
            .get()
            .addOnSuccessListener { docs ->
                val list = docs.mapNotNull { d ->
                    try {
                        HotelBooking(
                            bookingId = d.getString("bookingId") ?: d.id,
                            userId = d.getString("userId") ?: "",
                            userName = d.getString("userName") ?: "",
                            userPhone = d.getString("userPhone") ?: "",
                            hotelId = d.getString("hotelId") ?: "",
                            hotelName = d.getString("hotelName") ?: "",
                            hotelAddress = d.getString("hotelAddress") ?: "",
                            hotelPhone = d.getString("hotelPhone") ?: "",
                            hotelLat = d.getDouble("hotelLat") ?: 0.0,
                            hotelLon = d.getDouble("hotelLon") ?: 0.0,
                            checkInDate = d.getString("checkInDate") ?: "",
                            checkOutDate = d.getString("checkOutDate") ?: "",
                            guests = (d.getLong("guests") ?: 1).toInt(),
                            rooms = (d.getLong("rooms") ?: 1).toInt(),
                            pricePerNight = d.getDouble("pricePerNight") ?: 0.0,
                            totalPrice = d.getDouble("totalPrice") ?: 0.0,
                            specialRequests = d.getString("specialRequests") ?: "",
                            status = d.getString("status") ?: "Pending",
                            bookingTime = d.getLong("bookingTime") ?: 0L
                        )
                    } catch (e: Exception) { null }
                }
                callback(true, list)
            }
            .addOnFailureListener {
                Log.e(TAG, "Fetch failed", it)
                callback(false, emptyList())
            }
    }

    fun cancelBooking(bookingId: String, callback: (Boolean, String) -> Unit) {
        firestore.collection("hotelBookings").document(bookingId)
            .update("status", "Cancelled")
            .addOnSuccessListener { callback(true, "Booking cancelled") }
            .addOnFailureListener { callback(false, it.message ?: "Failed") }
    }
}