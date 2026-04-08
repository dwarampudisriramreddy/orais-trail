package com.ram.orais

import android.content.Context
import android.hardware.usb.*
import android.util.Log

class UniversalHidParser(
    private val context: Context,
    private val onButtonPress: (buttonData: ByteArray) -> Unit
) {

    private val usbManager: UsbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private var deviceConnection: UsbDeviceConnection? = null
    private var hidInterface: UsbInterface? = null
    private var inputEndpoint: UsbEndpoint? = null
    private var outputEndpoint: UsbEndpoint? = null

    private var isRunning = false
    private var listeningThread: Thread? = null

    fun start(device: UsbDevice) {
        if (!findHidInterface(device)) {
            Log.e(TAG, "No suitable HID interface found.")
            return
        }

        val conn = usbManager.openDevice(device)
        if (conn == null) {
            Log.e(TAG, "Could not open device.")
            return
        }

        if (!conn.claimInterface(hidInterface, true)) {
            Log.e(TAG, "Could not claim interface.")
            conn.close()
            return
        }
        deviceConnection = conn

        findEndpoints()

        if (inputEndpoint == null) {
            Log.e(TAG, "No input endpoint found.")
            stop()
            return
        }

        // You can optionally get and parse the report descriptor to dynamically understand the device
        val reportDescriptor = getHidReportDescriptor()
        if (reportDescriptor != null) {
            Log.d(TAG, "HID Report Descriptor found, length: ${reportDescriptor.size}")
            // TODO: Implement a HID Report Descriptor parser here.
            // This is a complex task needed for a truly "universal" parser.
            // It would tell you which bits in the input report correspond to which buttons.
        }

        startListening()
    }

    fun stop() {
        isRunning = false
        listeningThread?.interrupt()
        listeningThread = null
        try {
            deviceConnection?.releaseInterface(hidInterface)
            deviceConnection?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error while closing HID device.", e)
        }
        deviceConnection = null
        hidInterface = null
        inputEndpoint = null
        outputEndpoint = null
    }

    private fun findHidInterface(device: UsbDevice): Boolean {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass == UsbConstants.USB_CLASS_HID) {
                Log.d(TAG, "Found HID interface: $i")
                hidInterface = intf
                return true
            }
        }
        return false
    }

    private fun findEndpoints() {
        val intf = hidInterface ?: return
        for (j in 0 until intf.endpointCount) {
            val ep = intf.getEndpoint(j)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_INT) {
                if (ep.direction == UsbConstants.USB_DIR_IN) {
                    inputEndpoint = ep
                } else if (ep.direction == UsbConstants.USB_DIR_OUT) {
                    outputEndpoint = ep
                }
            }
        }
    }

    private fun getHidReportDescriptor(): ByteArray? {
        val intf = hidInterface ?: return null
        val conn = deviceConnection ?: return null

        val buffer = ByteArray(512) // Descriptors can be large
        val length = conn.controlTransfer(
            UsbConstants.USB_DIR_IN or UsbConstants.USB_TYPE_STANDARD or 0x01, // USB_RECIP_INTERFACE = 0x01
            0x06, // USB_REQUEST_GET_DESCRIPTOR = 0x06
            (0x22 shl 8), // HID Report Descriptor type (0x22)
            intf.id,
            buffer,
            buffer.size,
            2000
        )
        return if (length > 0) {
            buffer.copyOf(length)
        } else {
            Log.e(TAG, "Could not get HID Report Descriptor.")
            null
        }
    }

    private fun startListening() {
        val ep = inputEndpoint ?: return
        val conn = deviceConnection ?: return

        isRunning = true
        listeningThread = Thread {
            val buffer = ByteArray(ep.maxPacketSize)
            while (isRunning) {
                val len = conn.bulkTransfer(ep, buffer, buffer.size, 0) // Use 0 for indefinite timeout
                if (len > 0) {
                    val data = buffer.copyOf(len)
                    Log.d(TAG, "HID data received: ${data.joinToString { "%02X".format(it) }}")
                    // Notify the listener with the raw button data
                    onButtonPress(data)
                }
                if (Thread.currentThread().isInterrupted) {
                    isRunning = false
                    break
                }
            }
        }
        listeningThread?.start()
    }

    fun controlLight(data: ByteArray) {
        val conn = deviceConnection ?: return
        val intf = hidInterface ?: return

        // Sending data to the light is device-specific. It could be a SET_REPORT control transfer
        // or a write to an interrupt OUT endpoint. This is an example of SET_REPORT.
        val reportId = 0x00 // Assuming report ID 0 if not specified
        val result = conn.controlTransfer(
            UsbConstants.USB_DIR_OUT or UsbConstants.USB_TYPE_CLASS or 0x01, // USB_RECIP_INTERFACE = 0x01
            0x09,   // SET_REPORT
            (0x02 shl 8) or reportId, // Output report type (0x02)
            intf.id,
            data,
            data.size,
            2000
        )

        if (result < 0) {
            Log.e(TAG, "Failed to send control transfer for light.")
        } else {
            Log.d(TAG, "Control transfer for light sent successfully.")
        }
    }

    companion object {
        private const val TAG = "UniversalHidParser"
    }
}