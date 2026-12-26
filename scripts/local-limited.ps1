# Windows counterpart of local-limited.sh: one command, one hard memory cap.
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local-limited.ps1 npm run build --prefix web
#
# This process joins a job object before starting the command, so every child it
# creates shares the same limits and cannot leave them. Windows counts committed
# memory, which is stricter than the resident memory a cgroup counts.
#
# Overrides: ONEPUNCH_MEMORY_MB (3072), ONEPUNCH_CPU_CORES (2),
# ONEPUNCH_TIMEOUT_MINUTES (30, 0 disables it for dev servers).
$ErrorActionPreference = 'Stop'

if ($args.Count -eq 0) {
    [Console]::Error.WriteLine('Usage: local-limited.ps1 command [args...]')
    exit 2
}

function Read-Limit([string]$Name, [int]$Default) {
    $raw = [Environment]::GetEnvironmentVariable($Name)
    if ([string]::IsNullOrWhiteSpace($raw)) { return $Default }
    return [int]$raw
}

$memoryMB = Read-Limit 'ONEPUNCH_MEMORY_MB' 3072
$cpuCores = Read-Limit 'ONEPUNCH_CPU_CORES' 2
$timeoutMinutes = Read-Limit 'ONEPUNCH_TIMEOUT_MINUTES' 30

Add-Type -TypeDefinition @'
using System;
using System.ComponentModel;
using System.Runtime.InteropServices;
using System.Threading;

public static class OnepunchJob
{
    [StructLayout(LayoutKind.Sequential)]
    struct BasicLimits
    {
        public long PerProcessUserTimeLimit, PerJobUserTimeLimit;
        public uint LimitFlags;
        public UIntPtr MinimumWorkingSetSize, MaximumWorkingSetSize;
        public uint ActiveProcessLimit;
        public UIntPtr Affinity;
        public uint PriorityClass, SchedulingClass;
    }

    [StructLayout(LayoutKind.Sequential)]
    struct IoCounters { public ulong ReadOps, WriteOps, OtherOps, ReadBytes, WriteBytes, OtherBytes; }

    [StructLayout(LayoutKind.Sequential)]
    struct ExtendedLimits
    {
        public BasicLimits Basic;
        public IoCounters Io;
        public UIntPtr ProcessMemoryLimit, JobMemoryLimit, PeakProcessMemoryUsed, PeakJobMemoryUsed;
    }

    [StructLayout(LayoutKind.Sequential)]
    struct CpuRate { public uint ControlFlags, Rate; }

    [DllImport("kernel32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    static extern IntPtr CreateJobObject(IntPtr security, string name);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool SetInformationJobObject(IntPtr job, int infoClass, ref ExtendedLimits info, int length);
    [DllImport("kernel32.dll", SetLastError = true, EntryPoint = "SetInformationJobObject")]
    static extern bool SetCpuRate(IntPtr job, int infoClass, ref CpuRate info, int length);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool QueryInformationJobObject(IntPtr job, int infoClass, ref ExtendedLimits info, int length, IntPtr returned);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool AssignProcessToJobObject(IntPtr job, IntPtr process);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool TerminateJobObject(IntPtr job, uint exitCode);
    [DllImport("kernel32.dll")]
    static extern IntPtr GetCurrentProcess();

    const int ExtendedLimitInformation = 9, CpuRateControlInformation = 15;
    const uint ActiveProcess = 0x8, JobMemory = 0x200, KillOnJobClose = 0x2000;
    static IntPtr job;
    static Timer deadline;

    static void Check(bool ok) { if (!ok) throw new Win32Exception(); }

    public static void Enter(long memoryBytes, int cpuCores, int timeoutMinutes)
    {
        job = CreateJobObject(IntPtr.Zero, null);
        Check(job != IntPtr.Zero);
        var limits = new ExtendedLimits();
        limits.Basic.LimitFlags = JobMemory | ActiveProcess | KillOnJobClose;
        limits.Basic.ActiveProcessLimit = 256;
        limits.JobMemoryLimit = new UIntPtr((ulong)memoryBytes);
        Check(SetInformationJobObject(job, ExtendedLimitInformation, ref limits, Marshal.SizeOf(limits)));

        // Hard cap, in hundredths of a percent of the whole machine.
        var rate = new CpuRate();
        rate.ControlFlags = 0x1 | 0x4;
        rate.Rate = (uint)Math.Max(1, Math.Min(10000, 10000L * cpuCores / Environment.ProcessorCount));
        Check(SetCpuRate(job, CpuRateControlInformation, ref rate, Marshal.SizeOf(rate)));

        Check(AssignProcessToJobObject(job, GetCurrentProcess()));
        if (timeoutMinutes > 0)
            deadline = new Timer(_ => {
                Console.Error.WriteLine("Stopped: the " + timeoutMinutes + " minute limit was reached.");
                TerminateJobObject(job, 124);
            }, null, TimeSpan.FromMinutes(timeoutMinutes), Timeout.InfiniteTimeSpan);
    }

    static ExtendedLimits Read()
    {
        var limits = new ExtendedLimits();
        Check(QueryInformationJobObject(job, ExtendedLimitInformation, ref limits, Marshal.SizeOf(limits), IntPtr.Zero));
        return limits;
    }

    public static long Limit() { return (long)Read().JobMemoryLimit.ToUInt64(); }
    public static long Peak() { return (long)Read().PeakJobMemoryUsed.ToUInt64(); }
}
'@

[OnepunchJob]::Enter([long]$memoryMB * 1MB, $cpuCores, $timeoutMinutes)
$limit = [OnepunchJob]::Limit()
if ($limit -ne [long]$memoryMB * 1MB) {
    [Console]::Error.WriteLine('The memory cap was not applied; refusing to run the command.')
    exit 1
}
[Console]::Error.WriteLine("Verified process-tree limit: $limit bytes, $cpuCores CPU equivalents.")

$command = $args[0]
$rest = @($args | Select-Object -Skip 1)
# A native tool writing to stderr is not a failure; its exit code is.
$ErrorActionPreference = 'Continue'
$global:LASTEXITCODE = 0
& $command @rest
$code = $LASTEXITCODE
[Console]::Error.WriteLine(('Peak process-tree memory: {0:N0} MB of {1:N0} MB.' -f ([OnepunchJob]::Peak() / 1MB), $memoryMB))
exit $code
