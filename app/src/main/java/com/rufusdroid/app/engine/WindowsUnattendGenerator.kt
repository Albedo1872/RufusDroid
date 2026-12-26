package com.rufusdroid.app.engine

/**
 * Generates a Rufus-style autounattend.xml for Windows 10/11 (amd64) to skip
 * hardware checks (TPM/RAM/Secure Boot), bypass Microsoft account requirement,
 * disable automatic BitLocker encryption, skip privacy prompts, and optionally
 * pre-create a local administrator account.
 */
object WindowsUnattendGenerator {

    fun generateOrNull(request: WindowsIsoRequest): String? {
        val localUser = request.localUsername.trim()
        val hasAny = request.bypassTpmRamSecureBoot ||
            request.bypassOnlineAccount ||
            request.disableBitLocker ||
            request.disableDataCollection ||
            localUser.isNotEmpty()
        if (!hasAny) return null

        val sb = StringBuilder()
        sb.appendLine("""<?xml version="1.0" encoding="utf-8"?>""")
        sb.appendLine("""<unattend xmlns="urn:schemas-microsoft-com:unattend">""")

        if (request.bypassTpmRamSecureBoot) {
            val keys = listOf(
                "BypassTPMCheck",
                "BypassSecureBootCheck",
                "BypassRAMCheck",
                "BypassCPUCheck",
                "BypassStorageCheck",
                "BypassDiskCheck"
            )
            sb.appendLine("""  <settings pass="windowsPE">""")
            sb.appendLine("""    <component name="Microsoft-Windows-Setup" processorArchitecture="amd64" publicKeyToken="31bf3856ad364e35" language="neutral" versionScope="nonSxS" xmlns:wcm="http://schemas.microsoft.com/WMIConfig/2002/State">""")
            sb.appendLine("""      <RunSynchronous>""")
            keys.forEachIndexed { idx, key ->
                sb.appendLine("""        <RunSynchronousCommand wcm:action="add">""")
                sb.appendLine("""          <Order>${idx + 1}</Order>""")
                sb.appendLine("""          <Path>reg add HKLM\SYSTEM\Setup\LabConfig /v $key /t REG_DWORD /d 1 /f</Path>""")
                sb.appendLine("""        </RunSynchronousCommand>""")
            }
            sb.appendLine("""      </RunSynchronous>""")
            sb.appendLine("""    </component>""")
            sb.appendLine("""  </settings>""")
        }

        val specCmds = mutableListOf<String>()
        if (request.bypassOnlineAccount) {
            specCmds += """reg add HKLM\SOFTWARE\Microsoft\Windows\CurrentVersion\OOBE /v BypassNRO /t REG_DWORD /d 1 /f"""
        }
        if (request.disableBitLocker) {
            specCmds += """reg add HKLM\SYSTEM\CurrentControlSet\BitLocker /v PreventDeviceEncryption /t REG_DWORD /d 1 /f"""
        }
        if (request.disableDataCollection) {
            specCmds += """reg add HKLM\SOFTWARE\Policies\Microsoft\Windows\DataCollection /v AllowTelemetry /t REG_DWORD /d 0 /f"""
        }
        if (specCmds.isNotEmpty()) {
            sb.appendLine("""  <settings pass="specialize">""")
            sb.appendLine("""    <component name="Microsoft-Windows-Deployment" processorArchitecture="amd64" publicKeyToken="31bf3856ad364e35" language="neutral" versionScope="nonSxS" xmlns:wcm="http://schemas.microsoft.com/WMIConfig/2002/State">""")
            sb.appendLine("""      <RunSynchronous>""")
            specCmds.forEachIndexed { idx, cmd ->
                sb.appendLine("""        <RunSynchronousCommand wcm:action="add">""")
                sb.appendLine("""          <Order>${idx + 1}</Order>""")
                sb.appendLine("""          <Path>${escapeXml(cmd)}</Path>""")
                sb.appendLine("""        </RunSynchronousCommand>""")
            }
            sb.appendLine("""      </RunSynchronous>""")
            sb.appendLine("""    </component>""")
            sb.appendLine("""  </settings>""")
        }

        if (request.bypassOnlineAccount || request.disableDataCollection || localUser.isNotEmpty()) {
            sb.appendLine("""  <settings pass="oobeSystem">""")
            sb.appendLine("""    <component name="Microsoft-Windows-Shell-Setup" processorArchitecture="amd64" publicKeyToken="31bf3856ad364e35" language="neutral" versionScope="nonSxS" xmlns:wcm="http://schemas.microsoft.com/WMIConfig/2002/State">""")
            sb.appendLine("""      <OOBE>""")
            if (request.bypassOnlineAccount) {
                sb.appendLine("""        <HideOnlineAccountScreens>true</HideOnlineAccountScreens>""")
                sb.appendLine("""        <HideWirelessSetupInOOBE>true</HideWirelessSetupInOOBE>""")
            }
            if (request.disableDataCollection) {
                sb.appendLine("""        <ProtectYourPC>3</ProtectYourPC>""")
            }
            sb.appendLine("""      </OOBE>""")
            if (localUser.isNotEmpty()) {
                val escapedUser = escapeXml(localUser.take(20))
                sb.appendLine("""      <UserAccounts>""")
                sb.appendLine("""        <LocalAccounts>""")
                sb.appendLine("""          <LocalAccount wcm:action="add">""")
                sb.appendLine("""            <Name>$escapedUser</Name>""")
                sb.appendLine("""            <DisplayName>$escapedUser</DisplayName>""")
                sb.appendLine("""            <Group>Administrators</Group>""")
                sb.appendLine("""            <Password>""")
                sb.appendLine("""              <Value></Value>""")
                sb.appendLine("""              <PlainText>true</PlainText>""")
                sb.appendLine("""            </Password>""")
                sb.appendLine("""          </LocalAccount>""")
                sb.appendLine("""        </LocalAccounts>""")
                sb.appendLine("""      </UserAccounts>""")
            }
            sb.appendLine("""    </component>""")
            sb.appendLine("""  </settings>""")
        }

        sb.appendLine("""</unattend>""")
        return sb.toString()
    }

    fun escapeXml(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
