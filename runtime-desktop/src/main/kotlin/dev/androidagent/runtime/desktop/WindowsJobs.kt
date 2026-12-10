/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 *
 * This file is part of Hey Mike, which is dual-licensed. You may use it under
 * the terms of the GNU Affero General Public License, version 3, as published
 * by the Free Software Foundation, or under a commercial license from the
 * copyright holder. See LICENSE, LICENSE-COMMERCIAL.md and NOTICE.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
@file:Suppress("FunctionName", "PropertyName")

package dev.androidagent.runtime.desktop

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import com.sun.jna.platform.win32.BaseTSD
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.win32.StdCallLibrary
import java.io.File
import java.util.logging.Logger

/**
 * Windows Job Objects: one job per engine process, with `JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE`. Only this JVM
 * holds the job's handle (it is not inheritable), so when this JVM dies in any way Windows closes the handle and
 * ends every process in the job. A process in a job puts every process it starts in the same job.
 */
internal object WindowsJobs {
    private val log = Logger.getLogger("EngineProcesses")
    private val api: JobApi by lazy { Native.load("kernel32", JobApi::class.java) }

    /** A job made before its process starts, or why it could not be made. */
    class NewJob internal constructor(internal val handle: WinNT.HANDLE?, internal val failure: String?)

    /**
     * A new job with `JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE`, made before the process starts so that only opening
     * and assigning the process remain after the start: the gap in which a child can escape stays short, also
     * when JNA is loaded for the first time. Never throws.
     */
    fun newJob(): NewJob = try {
        val job = api.CreateJobObjectW(null, null)
        if (job == null) {
            NewJob(null, "CreateJobObject failed with error ${Native.getLastError()}")
        } else {
            val limits = JobExtendedLimits()
            limits.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE
            limits.write()
            if (api.SetInformationJobObject(job, JOB_OBJECT_EXTENDED_LIMIT_INFORMATION, limits.pointer, limits.size())) {
                warmUp(job)
                NewJob(job, null)
            } else {
                val error = Native.getLastError()
                Kernel32.INSTANCE.CloseHandle(job)
                NewJob(null, "SetInformationJobObject failed with error $error")
            }
        }
    } catch (e: Throwable) {
        if (e is VirtualMachineError) throw e
        NewJob(null, "Job Objects are not available: ${e.javaClass.simpleName}: ${e.message}")
    }

    /**
     * One harmless call of each function [attach] uses after the start, so that JNA's first-call setup of each is
     * paid now, before the child exists: this JVM's own process is opened and closed, and a null process is
     * offered to [job], which Windows refuses.
     */
    private fun warmUp(job: WinNT.HANDLE) {
        val kernel32 = Kernel32.INSTANCE
        kernel32.OpenProcess(WinNT.PROCESS_QUERY_LIMITED_INFORMATION, false, kernel32.GetCurrentProcessId())
            ?.let { kernel32.CloseHandle(it) }
        api.AssignProcessToJobObject(job, WinNT.HANDLE())
        Native.getLastError()
    }

    /** Closes a job whose process did not start. */
    fun discard(job: NewJob) {
        job.handle?.let { runCatching { Kernel32.INSTANCE.CloseHandle(it) } }
    }

    /**
     * Puts [root] in [newJob] and returns its tree. When [root] has already exited, there is nothing to hold:
     * [NoTree]. When the job cannot be used for another reason, falls back to a descendants snapshot plus
     * `taskkill /T /F`, and logs it.
     */
    fun attach(newJob: NewJob, root: Process, runTool: (List<String>) -> ToolRun): ProcessTree {
        val job = newJob.handle ?: return fallback(root, newJob.failure.orEmpty(), runTool)
        val error = try {
            assign(job, root)
        } catch (e: Throwable) {
            if (e is VirtualMachineError) throw e
            -1
        }
        if (error == 0) return JobTree(job, root)
        runCatching { Kernel32.INSTANCE.CloseHandle(job) }
        if (!root.isAlive) return NoTree
        return fallback(root, "AssignProcessToJobObject failed with error $error", runTool)
    }

    /** Opens [root] by its pid and assigns it to [job]: 0, or the Windows error. */
    private fun assign(job: WinNT.HANDLE, root: Process): Int {
        val process = Kernel32.INSTANCE.OpenProcess(WinNT.PROCESS_SET_QUOTA or WinNT.PROCESS_TERMINATE, false, root.pid().toInt())
            ?: return Native.getLastError().takeIf { it != 0 } ?: -1
        try {
            return if (api.AssignProcessToJobObject(job, process)) 0 else Native.getLastError().takeIf { it != 0 } ?: -1
        } finally {
            Kernel32.INSTANCE.CloseHandle(process)
        }
    }

    private fun fallback(root: Process, reason: String, runTool: (List<String>) -> ToolRun): ProcessTree {
        log.warning("$reason; process ${root.pid()} is ended by taskkill instead of a job")
        return SnapshotTree(root, taskkill(), runTool)
    }

    /** `%SystemRoot%\System32\taskkill.exe`, from the system folder Windows reports rather than the environment. */
    internal fun taskkill(): File? {
        val buffer = CharArray(MAX_PATH)
        val length = runCatching { api.GetSystemDirectoryW(buffer, buffer.size) }.getOrDefault(0)
        if (length <= 0 || length >= buffer.size) return null
        return File(String(buffer, 0, length), "taskkill.exe")
    }

    /** A root process and its tree in one job. The job is ended and its handle closed when the root exits. */
    private class JobTree(job: WinNT.HANDLE, root: Process) : ProcessTree {
        private var job: WinNT.HANDLE? = job

        init {
            root.onExit().whenComplete { _, _ -> close() }
        }

        @Synchronized
        override fun end(force: Boolean) {
            job?.let { runCatching { api.TerminateJobObject(it, 1) } }
        }

        @Synchronized
        private fun close() {
            val handle = job ?: return
            job = null
            runCatching { api.TerminateJobObject(handle, 1) }
            runCatching { Kernel32.INSTANCE.CloseHandle(handle) }
        }
    }

    private const val JOB_OBJECT_EXTENDED_LIMIT_INFORMATION = 9
    private const val JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE = 0x2000
    private const val MAX_PATH = 260
}

/** The kernel32 functions jna-platform does not map. */
private interface JobApi : StdCallLibrary {
    fun CreateJobObjectW(attributes: Pointer?, name: WString?): WinNT.HANDLE?
    fun SetInformationJobObject(job: WinNT.HANDLE, infoClass: Int, info: Pointer, length: Int): Boolean
    fun AssignProcessToJobObject(job: WinNT.HANDLE, process: WinNT.HANDLE): Boolean
    fun TerminateJobObject(job: WinNT.HANDLE, exitCode: Int): Boolean
    fun GetSystemDirectoryW(buffer: CharArray, size: Int): Int
}

/** `JOBOBJECT_BASIC_LIMIT_INFORMATION`. */
@Structure.FieldOrder(
    "PerProcessUserTimeLimit", "PerJobUserTimeLimit", "LimitFlags", "MinimumWorkingSetSize",
    "MaximumWorkingSetSize", "ActiveProcessLimit", "Affinity", "PriorityClass", "SchedulingClass",
)
internal class JobBasicLimits : Structure() {
    @JvmField var PerProcessUserTimeLimit: Long = 0
    @JvmField var PerJobUserTimeLimit: Long = 0
    @JvmField var LimitFlags: Int = 0
    @JvmField var MinimumWorkingSetSize: BaseTSD.SIZE_T = BaseTSD.SIZE_T()
    @JvmField var MaximumWorkingSetSize: BaseTSD.SIZE_T = BaseTSD.SIZE_T()
    @JvmField var ActiveProcessLimit: Int = 0
    @JvmField var Affinity: BaseTSD.ULONG_PTR = BaseTSD.ULONG_PTR()
    @JvmField var PriorityClass: Int = 0
    @JvmField var SchedulingClass: Int = 0
}

/** `JOBOBJECT_EXTENDED_LIMIT_INFORMATION`. */
@Structure.FieldOrder(
    "BasicLimitInformation", "IoInfo", "ProcessMemoryLimit", "JobMemoryLimit",
    "PeakProcessMemoryUsed", "PeakJobMemoryUsed",
)
internal class JobExtendedLimits : Structure() {
    @JvmField var BasicLimitInformation: JobBasicLimits = JobBasicLimits()
    @JvmField var IoInfo: WinNT.IO_COUNTERS = WinNT.IO_COUNTERS()
    @JvmField var ProcessMemoryLimit: BaseTSD.SIZE_T = BaseTSD.SIZE_T()
    @JvmField var JobMemoryLimit: BaseTSD.SIZE_T = BaseTSD.SIZE_T()
    @JvmField var PeakProcessMemoryUsed: BaseTSD.SIZE_T = BaseTSD.SIZE_T()
    @JvmField var PeakJobMemoryUsed: BaseTSD.SIZE_T = BaseTSD.SIZE_T()
}
