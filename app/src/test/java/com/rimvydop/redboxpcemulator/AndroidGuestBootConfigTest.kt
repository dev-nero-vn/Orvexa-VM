package com.rimvydop.redboxpcemulator

import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidGuestBootConfigTest {

    private fun vm(
        name: String = "ORVEXA Android 9",
        isoImage: String = "/data/user/0/com.rimvydop.redboxpcemulator/files/os-images/android-x86_64-9.0-r2.iso",
        isoImageName: String = "android-x86_64-9.0-r2.iso",
        firmwareMode: String = "Legacy BIOS"
    ) = VMModel(
        name = name,
        architecture = "x86_64",
        ram = "1536 MB",
        cpuCores = "2 cores",
        diskImage = "/data/user/0/com.rimvydop.redboxpcemulator/files/vm-disks/android.img",
        diskImageName = "android.img",
        isoImage = isoImage,
        isoImageName = isoImageName,
        firmwareMode = firmwareMode
    )

    @Test
    fun officialAndroidX86NineSavedVmUsesUefiAtLaunch() {
        val launchVm = vm().withGuestInputMode()

        assertEquals("UEFI (EDK2)", launchVm.firmwareMode)
        assertEquals("Tablet", launchVm.pointerMode)
    }

    @Test
    fun officialAndroidX86NineIsRecognizedFromFilePathWhenDisplayNameIsMissing() {
        val launchVm = vm(
            isoImageName = "",
            isoImage = "/data/user/0/com.rimvydop.redboxpcemulator/files/os-images/android-x86_64-9.0-r2.iso"
        ).withGuestInputMode()

        assertEquals("UEFI (EDK2)", launchVm.firmwareMode)
    }

    @Test
    fun otherAndroidImagesKeepTheirSelectedFirmwareMode() {
        val launchVm = vm(
            isoImage = "/storage/emulated/0/Download/custom-android.iso",
            isoImageName = "custom-android.iso"
        ).withGuestInputMode()

        assertEquals("Legacy BIOS", launchVm.firmwareMode)
        assertEquals("Tablet", launchVm.pointerMode)
    }

    @Test
    fun windowsVmKeepsLegacyBiosAndUsesMouseInput() {
        val launchVm = vm(
            name = "Windows 10",
            isoImage = "/storage/emulated/0/Download/Windows10.iso",
            isoImageName = "Windows10.iso"
        ).withGuestInputMode()

        assertEquals("Legacy BIOS", launchVm.firmwareMode)
        assertEquals("Mouse", launchVm.pointerMode)
    }
}
