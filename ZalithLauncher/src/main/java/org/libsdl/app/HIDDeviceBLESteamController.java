/*
 * This file is part of SDL3 android-project java code.
 * Licensed under the zlib license: https://www.libsdl.org/license.php
 */

package org.libsdl.app;

import androidx.annotation.Keep;

import android.Manifest;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.usb.UsbDevice;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

//import com.android.internal.util.HexDump;

@Keep
class HIDDeviceBLESteamController extends BluetoothGattCallback implements HIDDevice {

    private static final String TAG = "hidapi";
    private HIDDeviceManager mManager;
    private BluetoothDevice mDevice;
    private int mDeviceId;
    private BluetoothGatt mGatt;
    private boolean mIsRegistered = false;
    private boolean mIsConnected = false;
    private boolean mIsChromebook = false;
    private boolean mIsReconnecting = false;
    private boolean mHasEnabledNotifications = false;
    private boolean mHasSeenInputUpdate = false;
    private boolean mFrozen = false;
    private LinkedList<GattOperation> mOperations;
    GattOperation mCurrentOperation = null;
    private Handler mHandler;
    private int mProductId = -1;
    private int mReportId = 0;
    private UUID mInputCharacteristic;

    private static final int D0G_BLE2_PID = 0x1106;
    private static final int TRITON_BLE_PID = 0x1303;


    private static final int TRANSPORT_AUTO = 0;
    private static final int TRANSPORT_BREDR = 1;
    private static final int TRANSPORT_LE = 2;

    private static final int CHROMEBOOK_CONNECTION_CHECK_INTERVAL = 10000;

    static final UUID steamControllerService = UUID.fromString("100F6C32-1735-4313-B402-38567131E5F3");
    static final UUID inputCharacteristicD0G = UUID.fromString("100F6C33-1735-4313-B402-38567131E5F3");
    static final UUID inputCharacteristicTriton_0x45 = UUID.fromString("100F6C7A-1735-4313-B402-38567131E5F3");
    static final UUID inputCharacteristicTriton_0x47 = UUID.fromString("100F6C7C-1735-4313-B402-38567131E5F3");
    static final UUID reportCharacteristic = UUID.fromString("100F6C34-1735-4313-B402-38567131E5F3");
    static private final byte[] enterValveMode = new byte[] { (byte)0xC0, (byte)0x87, 0x03, 0x08, 0x07, 0x00 };

    private HashMap<Integer, BluetoothGattCharacteristic> mOutputReportChars = new HashMap<Integer, BluetoothGattCharacteristic>();

    static class GattOperation {
        private enum Operation {
            CHR_READ,
            CHR_WRITE,
            ENABLE_NOTIFICATION
        }

        Operation mOp;
        UUID mUuid;
        byte[] mValue;
        BluetoothGatt mGatt;
        Context mContext;
        boolean mResult = true;
        int mDelayMs = 0;

        private GattOperation(BluetoothGatt gatt, GattOperation.Operation operation, UUID uuid, Context context) {
            mGatt = gatt;
            mContext = context;
            mOp = operation;
            mUuid = uuid;
        }

        private GattOperation(BluetoothGatt gatt, GattOperation.Operation operation, UUID uuid, int delayMs, Context context) {
            mGatt = gatt;
            mContext = context;
            mOp = operation;
            mUuid = uuid;
            mDelayMs = delayMs;
        }

        private GattOperation(BluetoothGatt gatt, GattOperation.Operation operation, UUID uuid, byte[] value, Context context) {
            mGatt = gatt;
            mContext = context;
            mOp = operation;
            mUuid = uuid;
            mValue = value;
        }

        private GattOperation(BluetoothGatt gatt, GattOperation.Operation operation, UUID uuid, byte[] value, int delayMs, Context context) {
            mGatt = gatt;
            mContext = context;
            mOp = operation;
            mUuid = uuid;
            mValue = value;
            mDelayMs = delayMs;
        }

        /**
         * Starts the operation.
         *
         * @return true if the operation was actually started and a GATT
         *         callback is expected to finish it; false if it failed
         *         synchronously and no callback will come, in which case
         *         the caller must drop it instead of waiting forever.
         */
        public boolean run() {
            // This is executed in main thread
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && mContext == null) {
                Log.w(TAG, "Bluetooth connect permission is not granted; skipping GATT operation");
                mResult = false;
                return false;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    mContext.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                Log.w(TAG, "Bluetooth connect permission is not granted; skipping GATT operation");
                mResult = false;
                return false;
            }
            if (mGatt == null) {
                Log.w(TAG, "No GATT connection; skipping GATT operation " + mOp + " " + mUuid);
                mResult = false;
                return false;
            }

            BluetoothGattCharacteristic chr;

            switch (mOp) {
                case CHR_READ:
                    chr = getCharacteristic(mUuid);
                    if (chr == null) {
                        mResult = false;
                        return false;
                    }
                    //Log.v(TAG, "Reading characteristic " + chr.getUuid());
                    try {
                        if (!mGatt.readCharacteristic(chr)) {
                            Log.e(TAG, "Unable to read characteristic " + mUuid);
                            mResult = false;
                            return false;
                        }
                    } catch (SecurityException e) {
                        Log.w(TAG, "Bluetooth permission not granted while reading characteristic", e);
                        mResult = false;
                        return false;
                    }
                    mResult = true;
                    return true;
                case CHR_WRITE:
                    chr = getCharacteristic(mUuid);
                    if (chr == null) {
                        mResult = false;
                        return false;
                    }
                    //Log.v(TAG, "Writing characteristic " + chr.getUuid() + " value=" + HexDump.toHexString(value));
                    chr.setValue(mValue);
                    try {
                        if (!mGatt.writeCharacteristic(chr)) {
                            Log.e(TAG, "Unable to write characteristic " + mUuid);
                            mResult = false;
                            return false;
                        }
                    } catch (SecurityException e) {
                        Log.w(TAG, "Bluetooth permission not granted while writing characteristic", e);
                        mResult = false;
                        return false;
                    }
                    mResult = true;
                    return true;
                case ENABLE_NOTIFICATION:
                    chr = getCharacteristic(mUuid);
                    if (chr == null) {
                        Log.e(TAG, "Unable to find input characteristic " + mUuid);
                        mResult = false;
                        return false;
                    }
                    //Log.v(TAG, "Writing descriptor of " + chr.getUuid());
                    BluetoothGattDescriptor cccd = chr.getDescriptor(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"));
                    if (cccd == null) {
                        Log.e(TAG, "Unable to find CCCD for input characteristic " + mUuid);
                        mResult = false;
                        return false;
                    }
                    int properties = chr.getProperties();
                    byte[] value;
                    if ((properties & BluetoothGattCharacteristic.PROPERTY_NOTIFY) == BluetoothGattCharacteristic.PROPERTY_NOTIFY) {
                        value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
                    } else if ((properties & BluetoothGattCharacteristic.PROPERTY_INDICATE) == BluetoothGattCharacteristic.PROPERTY_INDICATE) {
                        value = BluetoothGattDescriptor.ENABLE_INDICATION_VALUE;
                    } else {
                        Log.e(TAG, "Unable to start notifications on input characteristic");
                        mResult = false;
                        return false;
                    }

                    try {
                        mGatt.setCharacteristicNotification(chr, true);
                        cccd.setValue(value);
                        if (!mGatt.writeDescriptor(cccd)) {
                            Log.e(TAG, "Unable to write descriptor " + mUuid);
                            mResult = false;
                            return false;
                        }
                    } catch (SecurityException e) {
                        Log.w(TAG, "Bluetooth permission not granted while enabling notifications", e);
                        mResult = false;
                        return false;
                    }
                    mResult = true;
                    return true;
                default:
                    mResult = false;
                    return false;
            }
        }

        public boolean finish() {
            return mResult;
        }

        public int getDelayMs() { return mDelayMs; }

        private BluetoothGattCharacteristic getCharacteristic(UUID uuid) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && mContext == null) {
                return null;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    mContext.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                return null;
            }
            BluetoothGatt gatt = mGatt;
            if (gatt == null) {
                return null;
            }
            try {
                BluetoothGattService valveService = gatt.getService(steamControllerService);
                if (valveService == null)
                    return null;
                return valveService.getCharacteristic(uuid);
            } catch (SecurityException e) {
                Log.w(TAG, "Bluetooth permission not granted while looking up characteristic", e);
                return null;
            }
        }

        static public GattOperation readCharacteristic(BluetoothGatt gatt, UUID uuid, Context context) {
            return new GattOperation(gatt, Operation.CHR_READ, uuid, context);
        }

        static public GattOperation writeCharacteristic(BluetoothGatt gatt, UUID uuid, byte[] value, Context context) {
            return new GattOperation(gatt, Operation.CHR_WRITE, uuid, value, context);
        }

        static public GattOperation enableNotification(BluetoothGatt gatt, UUID uuid, Context context) {
            return new GattOperation(gatt, Operation.ENABLE_NOTIFICATION, uuid, context);
        }

        static public GattOperation enableNotification(BluetoothGatt gatt, UUID uuid, int delayMs, Context context) {
            return new GattOperation(gatt, Operation.ENABLE_NOTIFICATION, uuid, delayMs, context);
        }
    }

    HIDDeviceBLESteamController(HIDDeviceManager manager, BluetoothDevice device) {
        mManager = manager;
        mDevice = device;
        mDeviceId = mManager.getDeviceIDForIdentifier(getIdentifier());
        mIsRegistered = false;
        mIsChromebook = SDLActivity.isChromebook();
        mOperations = new LinkedList<GattOperation>();
        mHandler = new Handler(Looper.getMainLooper());

        mGatt = connectGatt();
        mHasEnabledNotifications = false;
        mHasSeenInputUpdate = false;
        // final HIDDeviceBLESteamController finalThis = this;
        // mHandler.postDelayed(new Runnable() {
        //     @Override
        //     void run() {
        //         finalThis.checkConnectionForChromebookIssue();
        //     }
        // }, CHROMEBOOK_CONNECTION_CHECK_INTERVAL);
    }

    String getIdentifier() {
        Context context = mManager != null ? mManager.getContext() : null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && context == null) {
            return "SteamController.unknown";
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return "SteamController.unknown";
        }
        try {
            return String.format(Locale.ROOT, "SteamController.%s", mDevice.getAddress());
        } catch (SecurityException e) {
            Log.w(TAG, "Bluetooth permission not granted while reading controller address", e);
            return "SteamController.unknown";
        }
    }

    BluetoothGatt getGatt() {
        return mGatt;
    }

    // Because on Chromebooks we show up as a dual-mode device, it will attempt to connect TRANSPORT_AUTO, which will use TRANSPORT_BREDR instead
    // of TRANSPORT_LE.  Let's force ourselves to connect low energy.
    private BluetoothGatt connectGatt(boolean managed) {
        Context context = mManager != null ? mManager.getContext() : null;
        if (context == null) {
            Log.w(TAG, "Bluetooth connect permission is not granted; cannot connect controller");
            return null;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "Bluetooth connect permission is not granted; cannot connect controller");
            return null;
        }
        try {
            // minSdk is 26, so the TRANSPORT_LE overload (API 23+) is
            // always available; keep the fallback for devices where the
            // LE transport request itself fails.
            try {
                return mDevice.connectGatt(context, managed, this, TRANSPORT_LE);
            } catch (Exception e) {
                return mDevice.connectGatt(context, managed, this);
            }
        } catch (SecurityException e) {
            Log.w(TAG, "Bluetooth permission not granted while connecting to controller", e);
            return null;
        }
    }

    private BluetoothGatt connectGatt() {
        return connectGatt(false);
    }

    protected int getConnectionState() {

        HIDDeviceManager manager = mManager;
        if (manager == null) {
            // Shut down; assume disconnected.
            return BluetoothProfile.STATE_DISCONNECTED;
        }
        Context context = manager.getContext();
        if (context == null) {
            // We are lacking any context to get our Bluetooth information.  We'll just assume disconnected.
            return BluetoothProfile.STATE_DISCONNECTED;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return BluetoothProfile.STATE_DISCONNECTED;
        }

        BluetoothManager btManager = (BluetoothManager)context.getSystemService(Context.BLUETOOTH_SERVICE);
        if (btManager == null) {
            // This device doesn't support Bluetooth.  We should never be here, because how did
            // we instantiate a device to start with?
            return BluetoothProfile.STATE_DISCONNECTED;
        }

        try {
            return btManager.getConnectionState(mDevice, BluetoothProfile.GATT);
        } catch (SecurityException e) {
            Log.w(TAG, "Bluetooth permission not granted while checking connection state", e);
            return BluetoothProfile.STATE_DISCONNECTED;
        }
    }

    private void disconnectGattSafely() {
        Context context = mManager != null ? mManager.getContext() : null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && context == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        BluetoothGatt gatt = mGatt;
        try {
            if (gatt != null) {
                gatt.disconnect();
            }
        } catch (SecurityException e) {
            Log.w(TAG, "Bluetooth permission not granted while disconnecting controller", e);
        }
    }

    void reconnect() {

        if (getConnectionState() != BluetoothProfile.STATE_CONNECTED) {
            disconnectGattSafely();
            mGatt = connectGatt();
        }

    }

    protected void checkConnectionForChromebookIssue() {
        if (!mIsChromebook) {
            // We only do this on Chromebooks, because otherwise it's really annoying to just attempt
            // over and over.
            return;
        }

        Context context = mManager != null ? mManager.getContext() : null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && context == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        int connectionState = getConnectionState();

        switch (connectionState) {
            case BluetoothProfile.STATE_CONNECTED:
                if (!mIsConnected) {
                    // We are in the Bad Chromebook Place.  We can force a disconnect
                    // to try to recover.
                    Log.v(TAG, "Chromebook: We are in a very bad state; the controller shows as connected in the underlying Bluetooth layer, but we never received a callback.  Forcing a reconnect.");
                    mIsReconnecting = true;
                    disconnectGattSafely();
                    mGatt = connectGatt(false);
                    break;
                }
                else if (!isRegistered()) {
                    BluetoothGatt gatt = mGatt;
                    boolean hasServices = false;
                    if (gatt != null) {
                        try {
                            hasServices = !gatt.getServices().isEmpty();
                        } catch (SecurityException e) {
                            Log.w(TAG, "Bluetooth permission not granted while checking discovered services", e);
                        }
                    }
                    if (hasServices) {
                        Log.v(TAG, "Chromebook: We are connected to a controller, but never got our registration.  Trying to recover.");
                        probeService(this);
                    }
                    else {
                        Log.v(TAG, "Chromebook: We are connected to a controller, but never discovered services.  Trying to recover.");
                        mIsReconnecting = true;
                        disconnectGattSafely();
                        mGatt = connectGatt(false);
                        break;
                    }
                }
                else {
                    Log.v(TAG, "Chromebook: We are connected, and registered.  Everything's good!");
                    return;
                }
                break;

            case BluetoothProfile.STATE_DISCONNECTED:
                Log.v(TAG, "Chromebook: We have either been disconnected, or the Chromebook BtGatt.ContextMap bug has bitten us.  Attempting a disconnect/reconnect, but we may not be able to recover.");

                mIsReconnecting = true;
                disconnectGattSafely();
                mGatt = connectGatt(false);
                break;

            case BluetoothProfile.STATE_CONNECTING:
                Log.v(TAG, "Chromebook: We're still trying to connect.  Waiting a bit longer.");
                break;
        }

        final HIDDeviceBLESteamController finalThis = this;
        mHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                finalThis.checkConnectionForChromebookIssue();
            }
        }, CHROMEBOOK_CONNECTION_CHECK_INTERVAL);
    }

    private boolean isRegistered() {
        return mIsRegistered;
    }

    private void setRegistered() {
        mIsRegistered = true;
    }

    private boolean probeService(HIDDeviceBLESteamController controller) {

        if (isRegistered()) {
            return true;
        }

        if (!mIsConnected) {
            return false;
        }

        Context context = mManager != null ? mManager.getContext() : null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && context == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }

        Log.v(TAG, "probeService controller=" + controller);

        BluetoothGatt gatt = mGatt;
        if (gatt == null) {
            return false;
        }
        List<BluetoothGattService> services;
        try {
            services = gatt.getServices();
        } catch (SecurityException e) {
            Log.w(TAG, "Bluetooth permission not granted while probing services", e);
            return false;
        }
        if (services == null) {
            return false;
        }

        for (BluetoothGattService service : services) {
            if (service.getUuid().equals(steamControllerService)) {
                Log.v(TAG, "Found Valve steam controller service " + service.getUuid());

                for (BluetoothGattCharacteristic chr : service.getCharacteristics()) {
                    if (chr.getUuid().equals(inputCharacteristicTriton_0x45)) {
                        Log.v(TAG, "Found Triton input characteristic 0x45");
                        mProductId = TRITON_BLE_PID;
                        mReportId = 0x45;
                        mInputCharacteristic = chr.getUuid();
                    } else if (chr.getUuid().equals(inputCharacteristicTriton_0x47)) {
                        Log.v(TAG, "Found Triton input characteristic 0x47");
                        mProductId = TRITON_BLE_PID;
                        mReportId = 0x47;
                        mInputCharacteristic = chr.getUuid();
                    } else if (chr.getUuid().equals(inputCharacteristicD0G)) {
                        Log.v(TAG, "Found D0G input characteristic");
                        mProductId = D0G_BLE2_PID;
                        mReportId = 0x03;
                        mInputCharacteristic = chr.getUuid();
                    } else {
                        Pattern reportPattern = Pattern.compile("100F6C([0-9A-Z]{2})", Pattern.CASE_INSENSITIVE);
                        Matcher matcher = reportPattern.matcher(chr.getUuid().toString());

                        if (matcher.find()) {
                            try {
                                int reportId = Integer.parseInt(matcher.group(1), 16);

                                reportId -= 0x35;
                                if (reportId >= 0x80) {
                                    // This is a Triton output report characteristic that we need to care about.
                                    Log.v(TAG, "Found Triton output report 0x" + Integer.toString(reportId, 16));
                                    mOutputReportChars.put(reportId, chr);
                                }
                            }
                            catch (NumberFormatException nfe) {
                                Log.w(TAG, "Could not parse report characteristic " + chr.getUuid().toString() + ": " + nfe.toString());
                            }
                        }
                    }
                }

                for (BluetoothGattCharacteristic chr : service.getCharacteristics()) {
                    if (chr.getUuid().equals(mInputCharacteristic)) {
                        // Start notifications
                        BluetoothGattDescriptor cccd = chr.getDescriptor(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"));
                        if (cccd != null) {
                            enableNotification(chr.getUuid());
                        }
                    }
                }
                return true;
            }
        }

        if (services.isEmpty() && mIsChromebook && !mIsReconnecting) {
            Log.e(TAG, "Chromebook: Discovered services were empty; this almost certainly means the BtGatt.ContextMap bug has bitten us.");
            mIsConnected = false;
            mIsReconnecting = true;
            disconnectGattSafely();
            mGatt = connectGatt(false);
        }

        return false;
    }

    //////////////////////////////////////////////////////////////////////////////////////////////////////
    //////////////////////////////////////////////////////////////////////////////////////////////////////
    //////////////////////////////////////////////////////////////////////////////////////////////////////

    private void finishCurrentGattOperation() {
        GattOperation op = null;
        synchronized (mOperations) {
            if (mCurrentOperation != null) {
                op = mCurrentOperation;
                mCurrentOperation = null;
            }
        }
        if (op != null) {
            boolean result = op.finish(); // TODO: Maybe in main thread as well?

            // Our operation failed, let's add it back to the beginning of our queue.
            if (!result) {
                mOperations.addFirst(op);
            }
        }
        executeNextGattOperation();
    }

    private void executeNextGattOperation() {
        synchronized (mOperations) {
            if (mCurrentOperation != null)
                return;

            if (mOperations.isEmpty())
                return;

            mCurrentOperation = mOperations.removeFirst();
        }

        Runnable gattOperationRunnable = new Runnable() {
                @Override
                public void run() {
                    boolean started;
                    synchronized (mOperations) {
                        if (mCurrentOperation == null) {
                            Log.e(TAG, "Current operation null in executor?");
                            return;
                        }

                        GattOperation op = mCurrentOperation;
                        started = op.run();
                        if (!started) {
                            // The operation failed synchronously, so no GATT
                            // callback will ever finish it. Drop it (do not
                            // requeue it: retrying here could loop forever)
                            // and move on to the next operation below.
                            Log.w(TAG, "GATT operation failed to start, dropping it: " + op.mOp + " " + op.mUuid);
                            if (mCurrentOperation == op) {
                                mCurrentOperation = null;
                            }
                        }
                        // Otherwise wait for the GATT callback, which
                        // finishes this operation.
                    }
                    if (!started) {
                        executeNextGattOperation();
                    }
                }
            };

        if (mCurrentOperation.getDelayMs() == 0) {
            // Run in main thread
            mHandler.post(gattOperationRunnable);
        }
        else {
            // If we have a delay on this operation, wait before we post it.
            mHandler.postDelayed(gattOperationRunnable, mCurrentOperation.getDelayMs());
        }

    }

    private void queueGattOperation(GattOperation op) {
        synchronized (mOperations) {
            mOperations.add(op);
        }
        executeNextGattOperation();
    }

    private void enableNotification(UUID chrUuid) {
        HIDDeviceManager manager = mManager;
        if (manager == null) {
            Log.w(TAG, "Manager shut down; skipping enableNotification");
            return;
        }
        // Add a 500ms delay to notification write for Amazon Fire TV devices, as otherwise if we do this too quickly after connecting
        // it will return success and then silently drop the operation on the floor.
        GattOperation op = HIDDeviceBLESteamController.GattOperation.enableNotification(mGatt, chrUuid, 500, manager.getContext());
        queueGattOperation(op);

        // Amazon Fire devices can also silently timeout on writeDescriptor, so
        // set up a little delayed check that will attempt to write a second time.
        //
        // While this only seems to be needed on Amazon Fire TV devices at present, it
        // doesn't hurt to have a retry on other devices as well.
        //
        final HIDDeviceBLESteamController finalThis = this;
        final UUID finalUuid = chrUuid;
        mHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!finalThis.mHasEnabledNotifications) {

                    if (finalThis.mHasSeenInputUpdate) {
                        // Amazon Five devices may have enabled notifications on the input characteristic and not given us a callback. If we've seen
                        // input reports, though, somewhat by definition notifications are enabled.
                        Log.w(TAG, "WriteDescriptor has never returned, but we've seen input reports. Moving on with controller initialization.");
                        finalThis.mHasEnabledNotifications = true;
                        finalThis.enableValveMode();
                        return;
                    }

                    HIDDeviceManager retryManager = finalThis.mManager;
                    if (retryManager == null) {
                        Log.w(TAG, "Manager shut down; skipping enableNotification retry");
                        return;
                    }
                    // Give one more try.
                    GattOperation retry = HIDDeviceBLESteamController.GattOperation.enableNotification(finalThis.mGatt, finalUuid, 500, retryManager.getContext());
                    finalThis.queueGattOperation(retry);
                }
            }
        }, 1000);
    }

    void writeCharacteristic(UUID uuid, byte[] value) {
        HIDDeviceManager manager = mManager;
        if (manager == null) {
            Log.w(TAG, "Manager shut down; skipping writeCharacteristic");
            return;
        }
        GattOperation op = HIDDeviceBLESteamController.GattOperation.writeCharacteristic(mGatt, uuid, value, manager.getContext());
        queueGattOperation(op);
    }

    void readCharacteristic(UUID uuid) {
        HIDDeviceManager manager = mManager;
        if (manager == null) {
            Log.w(TAG, "Manager shut down; skipping readCharacteristic");
            return;
        }
        GattOperation op = HIDDeviceBLESteamController.GattOperation.readCharacteristic(mGatt, uuid, manager.getContext());
        queueGattOperation(op);
    }

    //////////////////////////////////////////////////////////////////////////////////////////////////////
    //////////////  BluetoothGattCallback overridden methods
    //////////////////////////////////////////////////////////////////////////////////////////////////////

    @Override
    public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
        //Log.v(TAG, "onConnectionStateChange status=" + status + " newState=" + newState);
        mIsReconnecting = false;
        if (newState == 2) {
            mIsConnected = true;
            // Run directly, without GattOperation
            if (!isRegistered()) {
                mHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        Context context = mManager != null ? mManager.getContext() : null;
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && context == null) {
                            return;
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                            return;
                        }
                        BluetoothGatt gatt = mGatt;
                        if (gatt == null) {
                            return;
                        }
                        try {
                            gatt.discoverServices();
                        } catch (SecurityException e) {
                            Log.w(TAG, "Bluetooth permission not granted while discovering services", e);
                        }
                    }
                });
            }
        }
        else if (newState == 0) {
            mIsConnected = false;
        }

        // Disconnection is handled in SteamLink using the ACTION_ACL_DISCONNECTED Intent.
    }

    @Override
    public void onServicesDiscovered(BluetoothGatt gatt, int status) {
        //Log.v(TAG, "onServicesDiscovered status=" + status);
        Context context = mManager != null ? mManager.getContext() : null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && context == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        if (gatt == null) {
            return;
        }
        if (status == 0) {
            List<BluetoothGattService> services;
            try {
                services = gatt.getServices();
            } catch (SecurityException e) {
                Log.w(TAG, "Bluetooth permission not granted while reading discovered services", e);
                return;
            }
            if (services == null || services.isEmpty()) {
                Log.v(TAG, "onServicesDiscovered returned zero services; something has gone horribly wrong down in Android's Bluetooth stack.");
                mIsReconnecting = true;
                mIsConnected = false;
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        (context != null && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)) {
                    try {
                        gatt.disconnect();
                    } catch (SecurityException e) {
                        Log.w(TAG, "Bluetooth permission not granted while disconnecting after service discovery", e);
                    }
                }
                mGatt = connectGatt(false);
            } else {
                if (getProductId() == TRITON_BLE_PID) {
                    // Android will not properly play well with Data Length Extensions without manually requesting a large MTU,
                    // and Triton controllers require DLE support.
                    //
                    // 517 is basically a "magic number" as far as Android's bluetooth code is concerned, so do not change
                    // this value. It is functionally "please enable data length extensions" on some Android builds.
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                            (context != null && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)) {
                    BluetoothGatt currentGatt = mGatt;
                    if (currentGatt != null) {
                        try {
                            currentGatt.requestMtu(517);
                        } catch (SecurityException e) {
                            Log.w(TAG, "Bluetooth permission not granted while requesting MTU", e);
                        }
                    }
                    }
                }

                probeService(this);
            }
        }
    }

    @Override
    public void onCharacteristicRead(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int status) {
        //Log.v(TAG, "onCharacteristicRead status=" + status + " uuid=" + characteristic.getUuid());

        HIDDeviceManager manager = mManager;
        if (manager != null && characteristic.getUuid().equals(reportCharacteristic) && !mFrozen) {
            manager.HIDDeviceReportResponse(getId(), characteristic.getValue());
        }

        finishCurrentGattOperation();
    }

    @Override
    public void onCharacteristicWrite(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int status) {
        //Log.v(TAG, "onCharacteristicWrite status=" + status + " uuid=" + characteristic.getUuid());

        if (characteristic.getUuid().equals(reportCharacteristic)) {
            // Only register controller with the native side once it has been fully configured
            HIDDeviceManager manager = mManager;
            if (manager != null && !isRegistered()) {
                Log.v(TAG, "Registering Steam Controller with ID: " + getId());
                manager.HIDDeviceConnected(getId(), getIdentifier(), getVendorId(), getProductId(), getSerialNumber(), getVersion(), getManufacturerName(), getProductName(), 0, 0, 0, 0, true, mReportId);
                setRegistered();
            }
        }

        finishCurrentGattOperation();
    }

    @Override
    public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
    // Enable this for verbose logging of controller input reports
        //Log.v(TAG, "onCharacteristicChanged uuid=" + characteristic.getUuid() + " data=" + HexDump.dumpHexString(characteristic.getValue()));

        HIDDeviceManager manager = mManager;
        if (manager != null && characteristic.getUuid().equals(mInputCharacteristic) && !mFrozen) {
            mHasSeenInputUpdate = true;
            manager.HIDDeviceInputReport(getId(), characteristic.getValue());
        }
    }

    @Override
    public void onDescriptorRead(BluetoothGatt gatt, BluetoothGattDescriptor descriptor, int status) {
        //Log.v(TAG, "onDescriptorRead status=" + status);
    }

    private void enableValveMode()
    {
        HIDDeviceManager manager = mManager;
        if (manager == null) {
            return;
        }
        Context context = manager.getContext();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && context == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        BluetoothGatt gatt = mGatt;
        if (gatt == null) {
            return;
        }
        BluetoothGattService valveService;
        try {
            valveService = gatt.getService(steamControllerService);
        } catch (SecurityException e) {
            Log.w(TAG, "Bluetooth permission not granted while looking up Valve service", e);
            return;
        }
        if (valveService == null)
            return;

        BluetoothGattCharacteristic reportChr = valveService.getCharacteristic(reportCharacteristic);
        if (reportChr != null) {
            if (getProductId() == TRITON_BLE_PID) {
                // For Triton we just mark things registered.
                Log.v(TAG, "Registering Triton Steam Controller with ID: " + getId());
                manager.HIDDeviceConnected(getId(), getIdentifier(), getVendorId(), getProductId(), getSerialNumber(), getVersion(), getManufacturerName(), getProductName(), 0, 0, 0, 0, true, mReportId);
                setRegistered();
            } else {
                // For the original controller, we need to manually enter Valve mode.
                Log.v(TAG, "Writing report characteristic to enter valve mode");
                reportChr.setValue(enterValveMode);
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        (context != null && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)) {
                    try {
                        gatt.writeCharacteristic(reportChr);
                    } catch (SecurityException e) {
                        Log.w(TAG, "Bluetooth permission not granted while entering Valve mode", e);
                    }
                }
            }
        }
    }

    @Override
    public void onDescriptorWrite(BluetoothGatt gatt, BluetoothGattDescriptor descriptor, int status) {
        BluetoothGattCharacteristic chr = descriptor.getCharacteristic();
        //Log.v(TAG, "onDescriptorWrite status=" + status + " uuid=" + chr.getUuid() + " descriptor=" + descriptor.getUuid());

        if (chr.getUuid().equals(mInputCharacteristic)) {
            mHasEnabledNotifications = true;
            enableValveMode();
        }

        finishCurrentGattOperation();
    }

    @Override
    public void onReliableWriteCompleted(BluetoothGatt gatt, int status) {
        //Log.v(TAG, "onReliableWriteCompleted status=" + status);
    }

    @Override
    public void onReadRemoteRssi(BluetoothGatt gatt, int rssi, int status) {
        //Log.v(TAG, "onReadRemoteRssi status=" + status);
    }

    @Override
    public void onMtuChanged(BluetoothGatt gatt, int mtu, int status) {
        //Log.v(TAG, "onMtuChanged status=" + status);
    }

    //////////////////////////////////////////////////////////////////////////////////////////////////////
    //////// Public API
    //////////////////////////////////////////////////////////////////////////////////////////////////////

    @Override
    public int getId() {
        return mDeviceId;
    }

    @Override
    public int getVendorId() {
        // Valve Corporation
        final int VALVE_USB_VID = 0x28DE;
        return VALVE_USB_VID;
    }

    @Override
    public int getProductId() {
        if (mProductId > 0) {
            // We've already set a product ID.
            return mProductId;
        }

        // On a transient failure (no context, permission not granted yet,
        // unreadable name) return the fallback WITHOUT caching it in
        // mProductId, so a later call can still detect a Triton once the
        // permission/name becomes available.
        Context context = mManager != null ? mManager.getContext() : null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && context == null) {
            return D0G_BLE2_PID;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return D0G_BLE2_PID;
        }

        String deviceName;
        try {
            deviceName = mDevice.getName();
        } catch (SecurityException e) {
            Log.w(TAG, "Bluetooth permission not granted while reading controller name", e);
            return D0G_BLE2_PID;
        }

        if (deviceName == null) {
            // Name not available yet; don't cache the fallback either.
            return D0G_BLE2_PID;
        } else if (deviceName.startsWith("Steam Ctrl")) {
            // We're a newer Triton device
            mProductId = TRITON_BLE_PID;
        } else {
            // We're an OG Steam Controller
            mProductId = D0G_BLE2_PID;
        }

        return mProductId;
    }

    @Override
    public String getSerialNumber() {
        // This will be read later via feature report by Steam
        return "12345";
    }

    @Override
    public int getVersion() {
        return 0;
    }

    @Override
    public String getManufacturerName() {
        return "Valve Corporation";
    }

    @Override
    public String getProductName() {
        return "Steam Controller";
    }

    @Override
    public UsbDevice getDevice() {
        return null;
    }

    @Override
    public boolean open() {
        return true;
    }

    @Override
    public int writeReport(byte[] report, boolean feature) {
        if (!isRegistered()) {
            Log.e(TAG, "Attempted writeReport before Steam Controller is registered!");
            if (mIsConnected) {
                probeService(this);
            }
            return -1;
        }

        if (feature) {
            // We need to skip the first byte, as that doesn't go over the air
            byte[] actual_report = Arrays.copyOfRange(report, 1, report.length - 1);
            //Log.v(TAG, "writeFeatureReport " + HexDump.dumpHexString(actual_report));
            writeCharacteristic(reportCharacteristic, actual_report);
            return report.length;
        } else {
            // If we're an original-recipe Steam Controller we just write to the characteristic directly.
            if (getProductId() == D0G_BLE2_PID) {
                //Log.v(TAG, "writeOutputReport " + HexDump.dumpHexString(report));
                writeCharacteristic(reportCharacteristic, report);
                return report.length;
            }

            // If we're a Triton, we need to find the correct report characteristic.
            if (report.length > 0) {
                int reportId = report[0] & 0xFF;
                BluetoothGattCharacteristic targetedReportCharacteristic = mOutputReportChars.get(reportId);
                if (targetedReportCharacteristic != null) {
                    byte[] actual_report = Arrays.copyOfRange(report, 1, report.length - 1);
                    //Log.v(TAG, "writeOutputReport 0x" + Integer.toString(reportId, 16) + " " + HexDump.dumpHexString(report));
                    writeCharacteristic(targetedReportCharacteristic.getUuid(), actual_report);
                    return report.length;
                } else {
                    Log.w(TAG, "Got report write request for unknown report type 0x" + Integer.toString(reportId, 16));
                }
            }
        }

        return -1;
    }

    @Override
    public boolean readReport(byte[] report, boolean feature) {
        if (!isRegistered()) {
            Log.e(TAG, "Attempted readReport before Steam Controller is registered!");
            if (mIsConnected) {
                probeService(this);
            }
            return false;
        }

        if (feature) {
            readCharacteristic(reportCharacteristic);
            return true;
        } else {
            // Not implemented
            return false;
        }
    }

    @Override
    public void close() {
    }

    @Override
    public void setFrozen(boolean frozen) {
        mFrozen = frozen;
    }

    @Override
    public void shutdown() {
        close();

        BluetoothGatt g = mGatt;
        if (g != null) {
            disconnectGattSafely();
            Context context = mManager != null ? mManager.getContext() : null;
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    (context != null && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)) {
            try {
                g.close();
            } catch (SecurityException e) {
                Log.w(TAG, "Bluetooth permission not granted while closing controller", e);
            }
            }
            mGatt = null;
        }
        mManager = null;
        mIsRegistered = false;
        mIsConnected = false;
        mOperations.clear();
    }

}
