package com.jgd.pothbondhu.myapplication.app

import android.Manifest
import android.app.DatePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telephony.SmsManager
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.*

class HotelBookingActivity : AppCompatActivity() {

    private lateinit var authRepository: AuthRepository
    private lateinit var bookingManager: HotelBookingManager

    private var hotelId = ""
    private var hotelName = ""
    private var hotelAddress = ""
    private var hotelPhone = ""
    private var hotelLat = 0.0
    private var hotelLon = 0.0
    private var pricePerNight = 0.0

    private lateinit var hotelNameText: TextView
    private lateinit var hotelAddressText: TextView
    private lateinit var hotelPriceText: TextView
    private lateinit var guestNameInput: EditText
    private lateinit var phoneInput: EditText
    private lateinit var checkInBtn: Button
    private lateinit var checkOutBtn: Button
    private lateinit var guestsInput: EditText
    private lateinit var roomsInput: EditText
    private lateinit var requestsInput: EditText
    private lateinit var totalPriceText: TextView
    private lateinit var confirmBtn: Button
    private lateinit var callBtn: Button
    private lateinit var progressBar: ProgressBar

    private var checkInDate: Date? = null
    private var checkOutDate: Date? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_hotel_booking)

        authRepository = AuthRepository()
        bookingManager = HotelBookingManager()

        readIntent()
        setupViews()
        setupToolbar()
        prefillUser()
    }

    private fun readIntent() {
        hotelId       = intent.getStringExtra("hotel_id") ?: ""
        hotelName     = intent.getStringExtra("hotel_name") ?: "Hotel"
        hotelAddress  = intent.getStringExtra("hotel_address") ?: ""
        hotelPhone    = intent.getStringExtra("hotel_phone") ?: ""
        hotelLat      = intent.getDoubleExtra("hotel_lat", 0.0)
        hotelLon      = intent.getDoubleExtra("hotel_lon", 0.0)
        pricePerNight = intent.getDoubleExtra("hotel_price", 0.0)
    }

    private fun setupViews() {
        hotelNameText    = findViewById(R.id.hotelName)
        hotelAddressText = findViewById(R.id.hotelAddress)
        hotelPriceText   = findViewById(R.id.hotelPrice)
        guestNameInput   = findViewById(R.id.guestNameInput)
        phoneInput       = findViewById(R.id.phoneInput)
        checkInBtn       = findViewById(R.id.checkInBtn)
        checkOutBtn      = findViewById(R.id.checkOutBtn)
        guestsInput      = findViewById(R.id.guestsInput)
        roomsInput       = findViewById(R.id.roomsInput)
        requestsInput    = findViewById(R.id.requestsInput)
        totalPriceText   = findViewById(R.id.totalPrice)
        confirmBtn       = findViewById(R.id.confirmBookingBtn)
        callBtn          = findViewById(R.id.callHotelBtn)
        progressBar      = findViewById(R.id.progressBar)

        hotelNameText.text    = hotelName
        hotelAddressText.text = "📍 $hotelAddress"
        hotelPriceText.text   = if (pricePerNight > 0)
            "💰 BDT ${"%.0f".format(pricePerNight)} / night"
        else "💰 Price on request"

        if (hotelPhone.isBlank()) callBtn.visibility = View.GONE

        checkInBtn.setOnClickListener  { pickDate(true) }
        checkOutBtn.setOnClickListener { pickDate(false) }
        confirmBtn.setOnClickListener  { submitBooking() }
        callBtn.setOnClickListener {
            if (hotelPhone.isNotBlank())
                startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$hotelPhone")))
        }
        guestsInput.setOnFocusChangeListener { _, _ -> updateTotal() }
        roomsInput.setOnFocusChangeListener  { _, _ -> updateTotal() }
    }

    private fun setupToolbar() {
        val tb = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(tb)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Book Hotel"
    }

    private fun prefillUser() {
        val uid = authRepository.getCurrentUserId() ?: return
        authRepository.getUserProfile(uid) { ok, u ->
            if (ok && u != null) {
                guestNameInput.setText(u.userName)
                phoneInput.setText(u.userPhone)
            }
        }
    }

    private fun pickDate(isCheckIn: Boolean) {
        val cal = Calendar.getInstance()
        if (!isCheckIn && checkInDate != null) {
            cal.time = checkInDate!!
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }

        DatePickerDialog(this, { _, y, m, d ->
            val picked = Calendar.getInstance()
            picked.set(y, m, d, 0, 0, 0)
            picked.set(Calendar.MILLISECOND, 0)
            val date = picked.time

            if (isCheckIn) {
                checkInDate = date
                checkInBtn.text = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(date)
                if (checkOutDate != null && !checkOutDate!!.after(date)) {
                    checkOutDate = null
                    checkOutBtn.text = "Select Date"
                }
            } else {
                if (checkInDate == null || date.after(checkInDate)) {
                    checkOutDate = date
                    checkOutBtn.text = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(date)
                } else {
                    Toast.makeText(this, "Check-out must be after check-in", Toast.LENGTH_SHORT).show()
                    return@DatePickerDialog
                }
            }
            updateTotal()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
            datePicker.minDate =
                if (isCheckIn) System.currentTimeMillis() - 1000
                else (checkInDate?.time ?: System.currentTimeMillis())
        }.show()
    }

    private fun updateTotal() {
        if (pricePerNight <= 0 || checkInDate == null || checkOutDate == null) {
            totalPriceText.text = "BDT 0"; return
        }
        val nights = ((checkOutDate!!.time - checkInDate!!.time) / 86_400_000L).toInt()
        val rooms = roomsInput.text.toString().toIntOrNull() ?: 1
        totalPriceText.text = "BDT ${"%.0f".format(nights * rooms * pricePerNight)}"
    }

    private fun submitBooking() {
        val name    = guestNameInput.text.toString().trim()
        val phone   = phoneInput.text.toString().trim()
        val guests  = guestsInput.text.toString().toIntOrNull() ?: 1
        val rooms   = roomsInput.text.toString().toIntOrNull() ?: 1
        val notes   = requestsInput.text.toString().trim()

        if (name.isBlank())      { guestNameInput.error = "Required"; return }
        if (phone.length < 10)   { phoneInput.error = "Invalid phone"; return }
        if (checkInDate == null) { Toast.makeText(this, "Pick check-in", Toast.LENGTH_SHORT).show(); return }
        if (checkOutDate == null){ Toast.makeText(this, "Pick check-out", Toast.LENGTH_SHORT).show(); return }

        val nights = ((checkOutDate!!.time - checkInDate!!.time) / 86_400_000L).toInt()
        val total  = nights * rooms * pricePerNight
        val fmt    = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())

        val booking = HotelBooking(
            userId = authRepository.getCurrentUserId() ?: "",
            userName = name, userPhone = phone,
            hotelId = hotelId, hotelName = hotelName,
            hotelAddress = hotelAddress, hotelPhone = hotelPhone,
            hotelLat = hotelLat, hotelLon = hotelLon,
            checkInDate = fmt.format(checkInDate!!),
            checkOutDate = fmt.format(checkOutDate!!),
            guests = guests, rooms = rooms,
            pricePerNight = pricePerNight, totalPrice = total,
            specialRequests = notes
        )

        progressBar.visibility = View.VISIBLE
        confirmBtn.isEnabled = false

        bookingManager.saveBooking(booking) { ok, msg, id ->
            progressBar.visibility = View.GONE
            confirmBtn.isEnabled = true
            if (ok) {
                if (hotelPhone.isNotBlank()) sendHotelSms(booking)
                showSuccessDialog(booking, id ?: "")
            } else Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
    }

    private fun sendHotelSms(b: HotelBooking) {
        try {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS)
                != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                    arrayOf(Manifest.permission.SEND_SMS), 200)
                return
            }
            val msg = """
                🏨 NEW BOOKING REQUEST
                Guest: ${b.userName}
                Phone: ${b.userPhone}
                In:  ${b.checkInDate}
                Out: ${b.checkOutDate}
                Guests: ${b.guests} | Rooms: ${b.rooms}
                ${if (b.specialRequests.isNotBlank()) "Notes: ${b.specialRequests}" else ""}
                - PothBondhu App
            """.trimIndent()
            SmsManager.getDefault().sendTextMessage(hotelPhone, null, msg, null, null)
        } catch (_: Exception) {}
    }

    private fun showSuccessDialog(b: HotelBooking, bookingId: String) {
        AlertDialog.Builder(this)
            .setTitle("✅ Booking Request Sent!")
            .setMessage("""
                Booking ID: ${bookingId.take(8)}
                Hotel: ${b.hotelName}
                Check-in:  ${b.checkInDate}
                Check-out: ${b.checkOutDate}
                Guests: ${b.guests} | Rooms: ${b.rooms}
                Total: BDT ${"%.0f".format(b.totalPrice)}
                ${if (hotelPhone.isNotBlank()) "\nThe hotel has been notified via SMS." else "\nPlease contact the hotel to confirm."}
            """.trimIndent())
            .setPositiveButton("OK") { _, _ -> finish() }
            .setNeutralButton("View on Map") { _, _ ->
                if (hotelLat != 0.0 && hotelLon != 0.0) {
                    startActivity(Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/maps/search/?api=1&query=$hotelLat,$hotelLon")))
                }
            }
            .setCancelable(false)
            .show()
    }

    override fun onSupportNavigateUp(): Boolean { finish(); return true }
}