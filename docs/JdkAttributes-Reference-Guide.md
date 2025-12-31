# JdkAttributes Reference Guide

## Table of Contents
- [Introduction](#introduction)
- [Attribute Categories](#attribute-categories)
- [Thread & Stack Trace Attributes](#1-thread--stack-trace-attributes)
- [CPU & Machine Load Attributes](#2-cpu--machine-load-attributes)
- [JVM & Recording Attributes](#3-jvm--recording-attributes)
- [I/O Attributes](#4-io-attributes)
- [Memory & Allocation Attributes](#5-memory--allocation-attributes)
- [Garbage Collection Attributes](#6-garbage-collection-attributes)
- [OS & Hardware Attributes](#7-os--hardware-attributes)
- [Thread Statistics Attributes](#8-thread-statistics-attributes)
- [Class Loading Attributes](#9-class-loading-attributes)
- [Compiler Attributes](#10-compiler-attributes)
- [Environment & Flags Attributes](#11-environment--flags-attributes)
- [Thread Dump & SafePoint Attributes](#12-thread-dump--safepoint-attributes)
- [Exception Attributes](#13-exception-attributes)
- [Old Object (Memory Leak) Attributes](#14-old-object-memory-leak-attributes)
- [Common Usage Patterns](#common-usage-patterns)
- [Best Practices](#best-practices)

---

## Introduction

`JdkAttributes` is a comprehensive collection of typed attributes that provide access to Java Flight Recorder (JFR) event data in the OpenJDK Mission Control (JMC) codebase. These attributes serve as the bridge between raw JFR data and structured analysis, enabling filtering, aggregation, and visualization of performance metrics.

**Key Benefits:**
- Type-safe access to JFR event fields
- Canonicalized attributes for consistent data access
- Support for both simple and derived/calculated attributes
- Integration with ItemFilters and Aggregators for flexible queries

---

## Attribute Categories

Attributes are organized into logical categories based on the type of information they provide:

1. **Thread & Stack Trace** - Method execution context and call stacks
2. **CPU & Machine Load** - Processor utilization metrics
3. **JVM & Recording** - Runtime and recording configuration
4. **I/O** - File and network operations
5. **Memory & Allocation** - Object allocation and memory pools
6. **Garbage Collection** - GC events and heap configuration
7. **OS & Hardware** - System resources
8. **Thread Statistics** - Thread lifecycle and counts
9. **Class Loading** - Class loading/unloading events
10. **Compiler** - JIT compilation metrics
11. **Environment & Flags** - JVM configuration and environment
12. **Thread Dump & SafePoint** - VM operations and dumps
13. **Exception** - Exception throwing
14. **Old Object** - Memory leak analysis
15. **Monitor** - Synchronization primitives
16. **And More...** - Various specialized attributes

---

## 1. Thread & Stack Trace Attributes

These attributes provide access to thread information and stack traces, essential for profiling and debugging.

### Core Thread Attributes

| Attribute | Type | Description | Example Usage |
|-----------|------|-------------|----------------|
| `EVENT_THREAD_NAME` | String | Name of the event thread | Filter by thread name: `ItemFilters.where(JdkAttributes.EVENT_THREAD_NAME, "main"::equals)` |
| `EVENT_THREAD_GROUP_NAME` | String | Name of the thread group | Group events by thread group |
| `EVENT_THREAD_ID` | IQuantity | Java thread ID (numeric) | Filter specific thread by ID |
| `JAVA_THREAD` | IMCThread | The Java thread object | Access thread information |
| `THREAD_SYSTEM_CPU_LOAD` | IQuantity | Thread system CPU load percentage | System CPU usage per thread |
| `THREAD_USER_CPU_LOAD` | IQuantity | Thread user CPU load percentage | User CPU usage per thread |

### Stack Trace Attributes

| Attribute | Type | Description | Key Usage |
|-----------|------|-------------|-------------|
| `STACK_TRACE_STRING` | String | Human-readable full stack trace | Display complete call stack |
| `STACK_TRACE_TOP_FRAME` | IMCFrame | Top frame (most recent) of stack trace | Access frame details |
| `STACK_TRACE_TOP_PACKAGE` | String | Package of top method | **Filter hot methods by package** |
| `STACK_TRACE_TOP_CLASS` | IMCType | Class of top method | Get class type information |
| `STACK_TRACE_TOP_CLASS_STRING` | String | Fully qualified class name | Filter by specific class |
| `STACK_TRACE_TOP_METHOD` | IMCMethod | Top method in stack trace | **Most important for hot methods analysis** |
| `STACK_TRACE_TOP_METHOD_STRING` | String | Human-readable method signature | Display method name |
| `STACK_TRACE_BOTTOM_FRAME` | IMCFrame | Bottom frame (root cause) of stack trace | Identify entry point |
| `STACK_TRACE_BOTTOM_METHOD` | IMCMethod | Bottom method in stack trace | Find root cause methods |
| `STACK_TRACE_BOTTOM_METHOD_STRING` | String | Bottom method as string | Display root method |
| `STACK_TRACE_TRUNCATED` | Boolean | Whether stack trace was truncated | Check completeness of trace |

---

## 2. CPU & Machine Load Attributes

Monitor system and JVM CPU utilization to identify performance bottlenecks.

| Attribute | Type | Description | Example Usage |
|-----------|------|-------------|----------------|
| `JVM_SYSTEM` | IQuantity | JVM system CPU load % | Monitor JVM system CPU usage |
| `JVM_USER` | IQuantity | JVM user CPU load % | Monitor JVM user CPU usage |
| `JVM_TOTAL` | IQuantity | Total JVM CPU load (system + user) | Overall JVM CPU utilization |
| `MACHINE_TOTAL` | IQuantity | Total machine CPU load | Machine-wide CPU usage |
| `OTHER_CPU` | IQuantity | Non-JVM CPU load | Calculate other process CPU usage |
| `OTHER_CPU_RATIO` | IQuantity | Ratio of non-JVM CPU usage | Percentage of CPU used by other processes |

**Usage Pattern:**
```java
IQuantity jvmCpu = items.getAggregate(
    Aggregators.avg(JdkAttributes.JVM_TOTAL)
);
```

---

## 3. JVM & Recording Attributes

Access JVM runtime information and recording configuration.

### JVM Information

| Attribute | Type | Description |
|-----------|------|-------------|
| `PID` | String | Process ID |
| `COMMAND_LINE` | String | JVM command line arguments |
| `JVM_START_TIME` | IQuantity | JVM start timestamp |
| `JVM_NAME` | String | JVM name/version |
| `JVM_PID` | Number | JVM process ID (raw number) |
| `JVM_VERSION` | String | JVM version string |
| `JVM_ARGUMENTS` | String | JVM arguments (flags) |
| `JAVA_ARGUMENTS` | String | Java application arguments |

### Recording Settings

| Attribute | Type | Description |
|-----------|------|-------------|
| `RECORDING_ID` | IQuantity | Recording identifier |
| `RECORDING_NAME` | String | Recording name |
| `RECORDING_START` | IQuantity | Recording start time |
| `RECORDING_DURATION` | IQuantity | Recording duration |
| `RECORDING_MAX_SIZE` | IQuantity | Maximum recording size |
| `RECORDING_MAX_AGE` | IQuantity | Maximum recording age |
| `RECORDING_DESTINATION` | String | Recording file destination |

### Recording Configuration

| Attribute | Type | Description |
|-----------|------|-------------|
| `REC_SETTING_FOR` | LabeledIdentifier | Setting target (event/setting) |
| `REC_SETTING_FOR_NAME` | String | Setting target name |
| `REC_SETTING_FOR_ID` | String | Setting target ID |
| `REC_SETTING_NAME` | String | Setting name |
| `REC_SETTING_VALUE` | String | Setting value |

---

## 4. I/O Attributes

Track file and network I/O operations for performance analysis.

| Attribute | Type | Description | Example Usage |
|-----------|------|-------------|----------------|
| `IO_PATH` | String | File/socket path | Identify file or socket path |
| `IO_FILE_BYTES_READ` | IQuantity | Bytes read from file | Track file read operations |
| `IO_FILE_BYTES_WRITTEN` | IQuantity | Bytes written to file | Track file write operations |
| `IO_FILE_FORCE_METADATA` | Boolean | Whether metadata update was forced | File metadata operation tracking |
| `IO_FILE_READ_EOF` | Boolean | End of file reached | Detect file read completion |
| `IO_SOCKET_BYTES_READ` | IQuantity | Bytes read from socket | Network read tracking |
| `IO_SOCKET_BYTES_WRITTEN` | IQuantity | Bytes written to socket | Network write tracking |
| `IO_SOCKET_READ_EOS` | Boolean | End of stream reached | Network read completion |
| `IO_SIZE` | IQuantity | Generic IO size | Unified IO size attribute |
| `IO_ADDRESS` | String | Socket address | Network address identification |
| `IO_HOST` | String | Socket host | Remote host identification |
| `IO_PORT` | IQuantity | Socket port number | Port number tracking |
| `IO_PORT_ON_ADDRESS` | Object | Combined port and address | Display "host:port" format |
| `IO_TIMEOUT` | IQuantity | IO timeout duration | Timeout monitoring |

---

## 5. Memory & Allocation Attributes

Monitor memory allocation patterns and object creation.

| Attribute | Type | Description | Key Usage |
|-----------|------|-------------|-------------|
| `TLAB_SIZE` | IQuantity | Thread Local Allocation Buffer size | TLAB allocation tracking |
| `ALLOCATION_SIZE` | IQuantity | Object allocation size | Track memory allocations |
| `TOTAL_ALLOCATION_SIZE` | IQuantity | Total allocation (inside/outside TLAB) | Total memory allocated |
| `ALLOCATION_CLASS` | IMCType | Class being allocated | Identify allocation hotspots by class |
| `OBJECT_CLASS` | IMCType | Object class type | Object type identification |
| `OBJECT_CLASS_FULLNAME` | String | Fully qualified class name | Filter by object class |
| `ALLOCATION_TIME` | IQuantity | Object allocation time | When object was allocated |

**Memory Pool Attributes:**
| Attribute | Type | Description |
|-----------|------|-------------|
| `INITIAL_SIZE` | IQuantity | Memory pool initial size |
| `RESERVED_SIZE` | IQuantity | Memory pool reserved size |
| `EXPANSION_SIZE` | IQuantity | Memory pool expansion size |
| `NON_PROFILED_SIZE` | IQuantity | Non-profiled memory size |
| `PROFILED_SIZE` | IQuantity | Profiled memory size |
| `NON_NMETHOD_SIZE` | IQuantity | Non-nmethod memory size |

---

## 6. Garbage Collection Attributes

Comprehensive GC analysis including configuration, events, and phases.

### GC Event Attributes

| Attribute | Type | Description | Key Usage |
|-----------|------|-------------|-------------|
| `GC_ID` | IQuantity | Garbage collection ID | Track individual GC events |
| `GC_NAME` | String | GC name (e.g., "G1 Young Generation") | Identify GC type |
| `GC_CAUSE` | String | GC cause (e.g., "Allocation Failure") | **Understand why GC triggered** |
| `GC_WHEN` | String | When GC occurred | Timing of GC events |
| `GC_TIME` | IQuantity | Total GC time | Monitor GC overhead |
| `GC_TIME_RATIO` | IQuantity | GC time ratio | Calculate % of time spent in GC |
| `GC_SUM_OF_PAUSES` | IQuantity | Sum of all pause times | Total GC pause duration |
| `GC_LONGEST_PAUSE` | IQuantity | Longest pause duration | **Identify worst GC pause** |
| `GC_PAUSE_TARGET` | IQuantity | Target pause time | Compare to GC goals |
| `GC_TIME_REAL` | IQuantity | Real time for GC | Wall-clock time |
| `GC_TIME_SYSTEM` | IQuantity | System time for GC | Kernel time spent in GC |
| `GC_TIME_USER` | IQuantity | User time for GC | Application time spent in GC |
| `GC_THRESHOLD` | IQuantity | GC threshold | GC triggering threshold |

### Heap Configuration

| Attribute | Type | Description |
|-----------|------|-------------|
| `HEAP_MAX_SIZE` | IQuantity | Maximum heap size |
| `HEAP_MIN_SIZE` | IQuantity | Minimum heap size |
| `HEAP_INITIAL_SIZE` | IQuantity | Initial heap size |
| `HEAP_TOTAL` | IQuantity | Total heap size |
| `HEAP_USED` | IQuantity | Heap used memory |
| `HEAP_OBJECT_ALIGNMENT` | IQuantity | Object alignment in bytes |
| `HEAP_ADDRESS_SIZE` | IQuantity | Heap address bits (32/64) |
| `HEAP_USE_COMPRESSED_OOPS` | Boolean | Uses compressed ordinary object pointers |
| `HEAP_COMPRESSED_OOPS_MODE` | String | Compressed oops mode |

### Generation Configuration

| Attribute | Type | Description |
|-----------|------|-------------|
| `YOUNG_GENERATION_MIN_SIZE` | IQuantity | Minimum young generation size |
| `YOUNG_GENERATION_MAX_SIZE` | IQuantity | Maximum young generation size |
| `YOUNG_COLLECTOR` | String | Young generation collector name |
| `OLD_COLLECTOR` | String | Old generation collector name |
| `NEW_RATIO` | IQuantity | New generation ratio |
| `TENURING_THRESHOLD_INITIAL` | IQuantity | Initial tenuring threshold |
| `TENURING_THRESHOLD_MAXIMUM` | IQuantity | Maximum tenuring threshold |

### TLAB Configuration

| Attribute | Type | Description |
|-----------|------|-------------|
| `USES_TLABS` | Boolean | Uses Thread Local Allocation Buffers |
| `TLAB_MIN_SIZE` | IQuantity | Minimum TLAB size |
| `TLAB_MAX_SIZE` | IQuantity | Maximum TLAB size |
| `TLAB_REFILL_WASTE_LIMIT` | IQuantity | TLAB refill waste limit |

### GC Thread Configuration

| Attribute | Type | Description |
|-----------|------|-------------|
| `PARALLEL_GC_THREADS` | IQuantity | Parallel GC thread count |
| `CONCURRENT_GC_THREADS` | IQuantity | Concurrent GC thread count |
| `USE_DYNAMIC_GC_THREADS` | Boolean | Uses dynamic GC threads |

### GC Explicit Control

| Attribute | Type | Description |
|-----------|------|-------------|
| `EXPLICIT_GC_CONCURRENT` | Boolean | Explicit GC is concurrent |
| `EXPLICIT_GC_DISABLED` | Boolean | Explicit GC disabled |

### GC Phase & Spaces

| Attribute | Type | Description |
|-----------|------|-------------|
| `GC_PHASE_NAME` | String | GC phase name |
| `GC_HEAPSPACE_COMMITTED` | IQuantity | Committed heap space |
| `GC_HEAPSPACE_RESERVED` | IQuantity | Reserved heap space |
| `GC_METASPACE_CAPACITY` | IQuantity | Metaspace capacity |
| `GC_METASPACE_COMMITTED` | IQuantity | Committed metaspace |
| `GC_METASPACE_RESERVED` | IQuantity | Reserved metaspace |
| `GC_METASPACE_USED` | IQuantity | Used metaspace |
| `GC_DATASPACE_COMMITTED` | IQuantity | Committed data space |
| `GC_DATASPACE_RESERVED` | IQuantity | Reserved data space |
| `GC_DATASPACE_USED` | IQuantity | Used data space |
| `GC_CLASSSPACE_COMMITTED` | IQuantity | Committed class space |
| `GC_CLASSSPACE_RESERVED` | IQuantity | Reserved class space |
| `GC_CLASSSPACE_USED` | IQuantity | Used class space |

---

## 7. OS & Hardware Attributes

System resource and hardware information.

### OS Attributes

| Attribute | Type | Description | Example Usage |
|-----------|------|-------------|----------------|
| `OS_MEMORY_TOTAL` | IQuantity | Total OS memory | System memory capacity |
| `OS_MEMORY_USED` | IQuantity | Used OS memory | System memory usage |
| `OS_VERSION` | String | OS version | Get OS details |
| `OS_SWITCH_RATE` | IQuantity | Context switch rate | Monitor context switches |

### Hardware Attributes

| Attribute | Type | Description |
|-----------|------|-------------|
| `HW_THREADS` | IQuantity | Number of hardware threads |
| `NUMBER_OF_CORES` | IQuantity | Number of CPU cores |
| `NUMBER_OF_SOCKETS` | IQuantity | Number of CPU sockets |
| `CPU_DESCRIPTION` | String | CPU description |
| `CPU_TYPE` | String | CPU type |

### Virtualization

| Attribute | Type | Description |
|-----------|------|-------------|
| `VIRTUALIZATION_NAME` | String | Virtualization name/platform |

---

## 8. Thread Statistics Attributes

Thread lifecycle and statistics metrics.

| Attribute | Type | Description | Example Usage |
|-----------|------|-------------|----------------|
| `THREADS_ACCUMULATED_COUNT` | IQuantity | Total threads created | Count total threads |
| `THREADS_ACTIVE_COUNT` | IQuantity | Active thread count | Currently active threads |
| `THREADS_DAEMON_COUNT` | IQuantity | Daemon thread count | Daemon threads |
| `THREADS_PEAK_COUNT` | IQuantity | Peak thread count | Maximum simultaneous threads |

**Raw Number Versions:**
- `THREADS_ACCUMULATED_COUNT_NUMBER`
- `THREADS_ACTIVE_COUNT_NUMBER`
- `THREADS_DAEMON_COUNT_NUMBER`
- `THREADS_PEAK_COUNT_NUMBER`

---

## 9. Class Loading Attributes

Track class loading, unloading, and ClassLoader statistics.

### Class Events

| Attribute | Type | Description | Key Usage |
|-----------|------|-------------|-------------|
| `CLASS_LOADED` | IMCType | Loaded class | Track which classes loaded |
| `CLASS_UNLOADED` | IMCType | Unloaded class | Track which classes unloaded |
| `CLASS_DEFINED` | IMCType | Defined class | Track class definitions |

### ClassLoader Attributes

| Attribute | Type | Description |
|-----------|------|-------------|
| `CLASS_DEFINING_CLASSLOADER` | IMCClassLoader | ClassLoader that defined class |
| `CLASS_DEFINING_CLASSLOADER_STRING` | String | String representation |
| `CLASS_INITIATING_CLASSLOADER` | IMCClassLoader | ClassLoader initiating load |
| `CLASS_INITIATING_CLASSLOADER_STRING` | String | String representation |
| `PARENT_CLASSLOADER` | IMCClassLoader | Parent ClassLoader |
| `PARENT_CLASSLOADER_STRING` | String | String representation |
| `CLASSLOADER` | IMCClassLoader | The ClassLoader |
| `CLASSLOADER_STRING` | String | String representation |
| `CLASSLOADER_LOADED_COUNT` | IQuantity | Loaded class count |
| `CLASSLOADER_UNLOADED_COUNT` | IQuantity | Unloaded class count |

### ClassLoader Statistics

| Attribute | Type | Description |
|-----------|------|-------------|
| `ANONYMOUS_BLOCK_SIZE` | IQuantity | Anonymous block size |
| `ANONYMOUS_CHUNK_SIZE` | IQuantity | Anonymous chunk size |
| `ANONYMOUS_CLASS_COUNT` | IQuantity | Anonymous class count |
| `BLOCK_SIZE` | IQuantity | Block size |
| `CHUNK_SIZE` | IQuantity | Chunk size |
| `CLASS_COUNT` | IQuantity | Class count |
| `CLASS_LOADER_DATA` | IQuantity | ClassLoader data address |

---

## 10. Compiler Attributes

JIT (Just-In-Time) compilation metrics and code cache analysis.

### Compilation Attributes

| Attribute | Type | Description | Key Usage |
|-----------|------|-------------|-------------|
| `COMPILER_COMPILATION_ID` | IQuantity | Compilation ID | Track JIT compilations |
| `COMPILER_CODE_SIZE` | IQuantity | Generated code size | Monitor compiled code size |
| `COMPILER_INLINED_SIZE` | IQuantity | Inlined code size | Track inlining |
| `COMPILER_METHOD` | IMCMethod | Compiled method | Get compiled method info |
| `COMPILER_METHOD_STRING` | String | Human-readable method name | Display method name |
| `COMPILER_FAILED_MESSAGE` | String | Failure message | Compilation failure reason |
| `COMPILER_STANDARD_COUNT` | IQuantity | Standard compilations | Count standard compiles |
| `COMPILER_OSR_COUNT` | IQuantity | On-stack replacement compiles | Count OSR compilations |
| `COMPILER_COMPILATION_LEVEL` | IQuantity | Compilation level (0-4) | **JIT compilation tier** |
| `COMPILER_COMPILATION_SUCCEEDED` | Boolean | Compilation succeeded | Check compilation success |
| `COMPILER_IS_OSR` | Boolean | Is OSR compilation | Identify OSR compilations |

### Code Cache Attributes

| Attribute | Type | Description |
|-----------|------|-------------|
| `CODE_HEAP` | String | Code heap type |
| `START_ADDRESS` | IQuantity | Start address |
| `COMMITTED_TOP` | IQuantity | Committed top address |
| `RESERVED_TOP` | IQuantity | Reserved top address |
| `ENTRIES` | IQuantity | Entry count |
| `METHODS` | IQuantity | Method count |
| `ADAPTORS` | IQuantity | Adaptor count |
| `FULL_COUNT` | IQuantity | Full count |
| `UNALLOCATED` | IQuantity | Unallocated capacity |

### Code Heap Details

**Profiled Methods:**
| Attribute | Type | Description |
|-----------|------|-------------|
| `PROFILED_UNALLOCATED` | IQuantity | Unallocated in profiled heap |
| `PROFILED_ENTRIES` | IQuantity | Entries in profiled heap |
| `PROFILED_METHODS` | IQuantity | Methods in profiled heap |

**Non-Profiled Methods:**
| Attribute | Type | Description |
|-----------|------|-------------|
| `NON_PROFILED_NMETHODS_UNALLOCATED` | IQuantity | Unallocated in non-profiled |
| `NON_PROFILED_NMETHODS_ENTRIES` | IQuantity | Entries in non-profiled |
| `NON_PROFILED_METHODS` | IQuantity | Methods in non-profiled |

**Non-NMethods:**
| Attribute | Type | Description |
|-----------|------|-------------|
| `NON_NMETHODS_UNALLOCATED` | IQuantity | Unallocated in non-nmethods |
| `NON_NMETHODS_ENTRIES` | IQuantity | Entries in non-nmethods |
| `NON_NMETHODS_ADAPTORS` | IQuantity | Adaptors in non-nmethods |

### Code Cache Sweep

| Attribute | Type | Description |
|-----------|------|-------------|
| `SWEEP_INDEX` | IQuantity | Sweep index |
| `SWEEP_FRACTION_INDEX` | IQuantity | Sweep fraction index |
| `SWEEP_METHOD_SWEPT` | IQuantity | Methods swept |
| `SWEEP_METHOD_FLUSHED` | IQuantity | Methods flushed |
| `SWEEP_METHOD_RECLAIMED` | IQuantity | Methods reclaimed |
| `SWEEP_METHOD_ZOMBIFIED` | IQuantity | Methods zombified |

---

## 11. Environment & Flags Attributes

Access JVM configuration and environment variables.

### Environment Variables

| Attribute | Type | Description | Example Usage |
|-----------|------|-------------|----------------|
| `ENVIRONMENT_KEY` | String | Environment variable key | Get env var name |
| `ENVIRONMENT_VALUE` | String | Environment variable value | Get env var value |

### JVM Flags

| Attribute | Type | Description |
|-----------|------|-------------|
| `FLAG_NAME` | String | Flag name |
| `FLAG_NEW_VALUE_BOOLEAN` | Boolean | New flag value (boolean) |
| `FLAG_NEW_VALUE_NUMBER` | IQuantity | New flag value (number) |
| `FLAG_NEW_VALUE_TEXT` | String | New flag value (text) |
| `FLAG_OLD_VALUE_BOOLEAN` | Boolean | Old flag value (boolean) |
| `FLAG_OLD_VALUE_NUMBER` | IQuantity | Old flag value (number) |
| `FLAG_OLD_VALUE_TEXT` | String | Old flag value (text) |
| `FLAG_ORIGIN` | String | Flag origin |
| `FLAG_VALUE_BOOLEAN` | Boolean | Current flag value (boolean) |
| `FLAG_VALUE_NUMBER` | IQuantity | Current flag value (number) |
| `FLAG_VALUE_NUMBER_RAW` | Number | Raw flag value number |
| `FLAG_VALUE_TEXT` | String | Current flag value (text) |

---

## 12. Thread Dump & SafePoint Attributes

VM operations and thread dumps.

| Attribute | Type | Description | Example Usage |
|-----------|------|-------------|----------------|
| `THREAD_DUMP_RESULT` | String | Thread dump result | Thread dump status |
| `DUMP_REASON` | String | Dump reason | Why dump occurred |
| `DUMP_REASON_RECORDING_ID` | String | Dump reason recording ID | Associated recording ID |

### VM Operations

| Attribute | Type | Description |
|-----------|------|-------------|
| `BLOCKING` | Boolean | Whether operation is blocking |
| `SAFEPOINT` | Boolean | Whether at safepoint |
| `OPERATION` | String | VM operation name |
| `CALLER` | IMCThread | Caller thread |

---

## 13. Exception Attributes

Track exception throwing for error analysis.

| Attribute | Type | Description | Example Usage |
|-----------|------|-------------|----------------|
| `EXCEPTION_THROWABLES_COUNT` | IQuantity | Exception count | Count exceptions |
| `EXCEPTION_THROWNCLASS` | IMCType | Thrown exception class | Exception type |
| `EXCEPTION_THROWNCLASS_NAME` | String | Thrown class name | Exception class name |
| `EXCEPTION_MESSAGE` | String | Exception message | Exception message |

**Raw Number Version:**
- `EXCEPTION_THROWABLES_COUNT_NUMBER`

---

## 14. Old Object (Memory Leak) Attributes

Memory leak analysis using old object references.

| Attribute | Type | Description | Key Usage |
|-----------|------|-------------|-------------|
| `OBJECT` | IMCOldObject | Old object reference | **Identify leaked objects** |
| `ALLOCATION_TIME` | IQuantity | Object allocation time | When object was allocated |
| `GC_ROOT` | IMCOldObjectGcRoot | GC root | Identify GC root |
| `OLD_OBJECT_CLASS` | IMCType | Old object class | Class of leaked object |
| `OLD_OBJECT_DESCRIPTION` | String | Old object description | Object description |
| `OLD_OBJECT_ARRAY_SIZE` | Long | Old object array size | Array size |
| `OLD_OBJECT_ADDRESS` | IQuantity | Old object address | Memory address |

---

## 15. Monitor & Lock Attributes

Synchronization and lock analysis.

| Attribute | Type | Description | Example Usage |
|-----------|------|-------------|----------------|
| `MONITOR_ADDRESS` | IQuantity | Monitor address | Lock address |
| `MONITOR_CLASS` | IMCType | Monitor class | Lock class |
| `MONITOR_PREVIOUS_OWNER` | IMCThread | Previous monitor owner | Previous thread holding lock |

---

## 16. Biased Locking Attributes

Lock biasing analysis for performance optimization.

| Attribute | Type | Description |
|-----------|------|-------------|
| `BIASED_REVOCATION_LOCK_CLASS` | IMCType | Lock class for revocation |
| `BIASED_REVOCATION_CLASS` | IMCType | Revoked class |
| `BIASED_REVOCATION_DISABLE_BIASING` | Boolean | Disable biasing |

---

## 17. Reference Statistics Attributes

Object reference tracking.

| Attribute | Type | Description |
|-----------|------|-------------|
| `REFERENCE_COUNT` | IQuantity | Reference count |
| `REFERENCE_STATISTICS_TYPE` | String | Reference type |
| `REFERENCE_STATISTICS_COUNT` | IQuantity | Reference statistics count |

**Raw Number Version:**
- `REFERENCE_STATISTICS_COUNT_NUMBER`

---

## 18. Native Library Attributes

Native library loading and memory layout.

| Attribute | Type | Description |
|-----------|------|-------------|
| `NATIVE_LIBRARY_NAME` | String | Native library name |
| `BASE_ADDRESS` | IQuantity | Base address |
| `TOP_ADDRESS` | IQuantity | Top address |

---

## 19. Constant Pool Attributes

Constant pool information for class analysis.

| Attribute | Type | Description |
|-----------|------|-------------|
| `CONSTANT_POOLS_NAME` | String | Constant pool name |
| `CONSTANT_POOLS_COUNT` | IQuantity | Constant pool count |
| `CONSTANT_POOLS_SIZE` | IQuantity | Constant pool size |
| `CONSTANT_TYPE` | String | Constant type |
| `CONSTANT_VALUE` | String | Constant value |

---

## 20. Finalizer & Agent Attributes

Finalization and JVM agent information.

### Finalizer Attributes

| Attribute | Type | Description |
|-----------|------|-------------|
| `TOTAL_FINALIZERS_RUN` | IQuantity | Total finalizers run |
| `FINALIZABLE_CLASS` | IMCType | Finalizable class |
| `FINALIZABLE_CLASS_NAME` | String | Finalizable class name |

**Raw Number Version:**
- `TOTAL_FINALIZERS_RUN_NUMBER`

### Agent Attributes

| Attribute | Type | Description |
|-----------|------|-------------|
| `AGENT_DYNAMIC` | Boolean | Is dynamic agent |
| `AGENT_NAME` | String | Agent name |
| `AGENT_OPTIONS` | String | Agent options |
| `AGENT_INITIALIZATION_TIME` | IQuantity | Agent init time |
| `AGENT_INITIALIZATION_DURATION` | IQuantity | Agent init duration |

---

## 21. Inflation & Shutdown Attributes

JVM operational events.

| Attribute | Type | Description |
|-----------|------|-------------|
| `INFLATION_REASON` | String | Inflation reason |
| `SHUTDOWN_REASON` | String | Shutdown reason |

---

## 22. Module Attributes

JPMS module information.

| Attribute | Type | Description |
|-----------|------|-------------|
| `EXPORTED_PACKAGE` | IMCPackage | Exported package |
| `EXPORTING_MODULE` | IMCModule | Exporting module |

---

## 23. Sample & Count Attributes

Generic counting and sampling.

| Attribute | Type | Description |
|-----------|------|-------------|
| `SAMPLE_WEIGHT` | IQuantity | Sample weight |
| `COUNT` | IQuantity | Generic count |

---

## 24. RSS (Resident Set Size) Attributes

Memory residency metrics.

| Attribute | Type | Description | Example Usage |
|-----------|------|-------------|----------------|
| `RSS_SIZE` | IQuantity | RSS size | Current resident memory |
| `RSS_PEAK` | IQuantity | RSS peak | Peak resident memory |

---

## Common Usage Patterns

### Pattern 1: Finding Hot Methods by Package

Filter execution samples to identify CPU-intensive methods in specific packages:

```java
import org.openjdk.jmc.flightrecorder.JfrLoaderToolkit;
import org.openjdk.jmc.common.item.IItemCollection;
import org.openjdk.jmc.common.item.ItemFilters;
import org.openjdk.jmc.flightrecorder.jdk.JdkAttributes;

// Load JFR file
IItemCollection items = JfrLoaderToolkit.loadEvents(new File("recording.jfr"));

// Filter by package
IItemCollection packageMethods = items
    .apply(JdkFilters.EXECUTION_SAMPLE)
    .apply(ItemFilters.where(
        JdkAttributes.STACK_TRACE_TOP_PACKAGE,
        "com.example.service"::equals
    ));

// Group and count
ItemHistogram hotMethods = new ItemHistogramBuilder()
    .addCountColumn()
    .build(packageMethods, JdkAttributes.STACK_TRACE_TOP_METHOD);
```

### Pattern 2: Finding Hot Methods by Class

Identify performance bottlenecks in specific classes:

```java
IItemCollection classMethods = items
    .apply(JdkFilters.EXECUTION_SAMPLE)
    .apply(ItemFilters.where(
        JdkAttributes.STACK_TRACE_TOP_CLASS_STRING,
        "com.example.MyClass"::equals
    ));

ItemHistogram histogram = new ItemHistogramBuilder()
    .addCountColumn()
    .build(classMethods, JdkAttributes.STACK_TRACE_TOP_METHOD);
```

### Pattern 3: Analyzing GC Performance

Identify GC pauses and their causes:

```java
IItemCollection gcEvents = items.apply(JdkFilters.GARBAGE_COLLECTION);

// Get longest GC pause
IQuantity longestPause = gcEvents.getAggregate(
    Aggregators.max(JdkAttributes.GC_LONGEST_PAUSE)
);

// Get GC causes
ItemHistogram gcCauses = new ItemHistogramBuilder()
    .addCountColumn()
    .build(gcEvents, JdkAttributes.GC_CAUSE);
```

### Pattern 4: Thread Analysis

Analyze thread behavior and CPU usage:

```java
IItemCollection threadEvents = items.apply(JdkFilters.EXECUTION_SAMPLE);

// Filter by thread name
IItemCollection mainThread = threadEvents.apply(
    ItemFilters.where(
        JdkAttributes.EVENT_THREAD_NAME,
        "main"::equals
    )
);

// Calculate average CPU usage
IQuantity avgCpu = mainThread.getAggregate(
    Aggregators.avg(JdkAttributes.THREAD_USER_CPU_LOAD)
);
```

### Pattern 5: Memory Allocation Analysis

Track object allocation patterns:

```java
IItemCollection allocations = items.apply(JdkFilters.OBJECT_ALLOCATION);

// Group by allocating class
ItemHistogram allocationByClass = new ItemHistogramBuilder()
    .addCountColumn()
    .addColumn(JdkAttributes.TOTAL_ALLOCATION_SIZE)
    .build(allocations, JdkAttributes.ALLOCATION_CLASS);
```

### Pattern 6: Exception Analysis

Count and analyze exceptions:

```java
IItemCollection exceptions = items.apply(JdkFilters.EXCEPTION);

// Group by exception type
ItemHistogram exceptionCounts = new ItemHistogramBuilder()
    .addCountColumn()
    .build(exceptions, JdkAttributes.EXCEPTION_THROWNCLASS_NAME);
```

### Pattern 7: I/O Performance Analysis

Monitor file and network I/O:

```java
IItemCollection ioEvents = items.apply(
    ItemFilters.or(JdkFilters.FILE_READ, JdkFilters.SOCKET_READ)
);

// Calculate total bytes read
IQuantity totalBytesRead = ioEvents.getAggregate(
    Aggregators.sum(JdkAttributes.IO_FILE_BYTES_READ)
);
```

### Pattern 8: Combined Filters

Combine multiple filters for precise analysis:

```java
IItemCollection filtered = items
    .apply(JdkFilters.EXECUTION_SAMPLE)
    .apply(ItemFilters.and(
        ItemFilters.where(
            JdkAttributes.STACK_TRACE_TOP_PACKAGE,
            pkg -> pkg.startsWith("com.example")
        ),
        ItemFilters.where(
            JdkAttributes.EVENT_THREAD_NAME,
            name -> !name.startsWith("pool-")
        )
    ));
```

---

## Best Practices

### 1. Choose Appropriate Attributes

- **Use `STACK_TRACE_TOP_METHOD_STRING`** for hot methods analysis (human-readable)
- **Use `STACK_TRACE_TOP_METHOD`** when you need programmatic access to method objects
- **Use `STACK_TRACE_TOP_PACKAGE`** for package-level filtering
- **Use `STACK_TRACE_TOP_CLASS_STRING`** for class-level filtering

### 2. Filter Before Aggregate

Always apply filters **before** aggregation to improve performance:

```java
// GOOD - Filter first
IItemCollection samples = items
    .apply(JdkFilters.EXECUTION_SAMPLE)
    .apply(packageFilter);
IQuantity count = samples.getAggregate(Aggregators.count());

// AVOID - Aggregate all items
IQuantity count = items.getAggregate(Aggregators.count());
```

### 3. Use Appropriate Aggregators

- **Count:** `Aggregators.count()` - Simple count
- **Average:** `Aggregators.avg(attribute)` - Mean value
- **Sum:** `Aggregators.sum(attribute)` - Total accumulation
- **Min/Max:** `Aggregators.min/max(attribute)` - Extremes
- **Distinct:** `Aggregators.distinct(attribute)` - Unique values

### 4. Handle Null Values

Attributes may return null for events where they don't apply:

```java
IQuantity cpu = items.getAggregate(Aggregators.avg(JdkAttributes.THREAD_USER_CPU_LOAD));
if (cpu != null) {
    // Handle null case
}
```

### 5. Use Type Safety

Leverage the typed nature of attributes for compile-time safety:

```java
// Type-safe filtering
IItemFilter filter = ItemFilters.where(
    JdkAttributes.STACK_TRACE_TOP_CLASS_STRING,
    className -> className.equals(targetClass)
);
```

### 6. Combine with JdkFilters

Use `JdkFilters` for event type filtering, then apply `JdkAttributes` for field filtering:

```java
IItemCollection executionSamples = items
    .apply(JdkFilters.EXECUTION_SAMPLE)  // Event type filter
    .apply(ItemFilters.where(
        JdkAttributes.EVENT_THREAD_NAME,
        "main"::equals
    ));  // Field filter
```

### 7. Use ItemHistogram for Grouping

When analyzing patterns by categories:

```java
ItemHistogramBuilder builder = new ItemHistogramBuilder();
builder.addCountColumn();
builder.addPercentageColumn(
    "Percentage",
    Aggregators.count(),
    "Percentage",
    "Sample percentage over total"
);

ItemHistogram histogram = builder.build(
    filteredItems,
    JdkAttributes.STACK_TRACE_TOP_METHOD
);
```

### 8. Leverage Built-in Conversions

Many attributes have string versions for easier display:

- `STACK_TRACE_TOP_METHOD` → `STACK_TRACE_TOP_METHOD_STRING`
- `STACK_TRACE_TOP_CLASS` → `STACK_TRACE_TOP_CLASS_STRING`
- `CLASS_DEFINING_CLASSLOADER` → `CLASS_DEFINING_CLASSLOADER_STRING`

### 9. Performance Considerations

- **Prefer aggregating on filtered collections** rather than filtering after aggregation
- **Use `ItemFilters.or()`** for multiple alternatives
- **Use `ItemFilters.and()`** for combined conditions
- **Avoid excessive nesting** of filters when possible

### 10. Error Handling

Always handle potential exceptions when loading JFR files:

```java
try {
    IItemCollection items = JfrLoaderToolkit.loadEvents(file);
    // Analysis code
} catch (IOException | CouldNotLoadRecordingException e) {
    System.err.println("Error loading JFR file: " + e.getMessage());
}
```

---

## Complete Attribute Index

### A

- `AGENT_DYNAMIC`
- `AGENT_INITIALIZATION_DURATION`
- `AGENT_INITIALIZATION_TIME`
- `AGENT_NAME`
- `AGENT_OPTIONS`
- `ADAPTORS`
- `ALLOCATION_CLASS`
- `ALLOCATION_SIZE`
- `ALLOCATION_TIME`
- `ANONYMOUS_BLOCK_SIZE`
- `ANONYMOUS_CHUNK_SIZE`
- `ANONYMOUS_CLASS_COUNT`

### B

- `BASE_ADDRESS`
- `BIASED_REVOCATION_CLASS`
- `BIASED_REVOCATION_CLASS`
- `BIASED_REVOCATION_DISABLE_BIASING`
- `BIASED_REVOCATION_LOCK_CLASS`
- `BLOCKING`
- `BLOCK_SIZE`

### C

- `CLASS_COUNT`
- `CLASS_DEFINED`
- `CLASS_INITIATING_CLASSLOADER`
- `CLASS_INITIATING_CLASSLOADER_STRING`
- `CLASS_LOADED`
- `CLASS_LOADER`
- `CLASS_LOADER_DATA`
- `CLASS_LOADER_STRING`
- `CLASS_UNLOADED`
- `CLASS_DEFINING_CLASSLOADER`
- `CLASS_DEFINING_CLASSLOADER_STRING`
- `COMMAND_LINE`
- `COMMITTED_TOP`
- `COMPILER_CODE_SIZE`
- `COMPILER_COMPILATION_ID`
- `COMPILER_COMPILATION_LEVEL`
- `COMPILER_COMPILATION_SUCCEEDED`
- `COMPILER_FAILED_MESSAGE`
- `COMPILER_INLINED_SIZE`
- `COMPILER_IS_OSR`
- `COMPILER_METHOD`
- `COMPILER_METHOD_STRING`
- `COMPILER_OSR_COUNT`
- `COMPILER_STANDARD_COUNT`
- `CONSTANT_POOLS_COUNT`
- `CONSTANT_POOLS_NAME`
- `CONSTANT_POOLS_SIZE`
- `CONSTANT_TYPE`
- `CONSTANT_VALUE`
- `COUNT`

### D

- `DUMP_REASON`
- `DUMP_REASON_RECORDING_ID`

### E

- `ENTRIES`
- `ENVIRONMENT_KEY`
- `ENVIRONMENT_VALUE`
- `EVENT_THREAD_GROUP_NAME`
- `EVENT_THREAD_ID`
- `EVENT_THREAD_NAME`
- `EXCEPTION_MESSAGE`
- `EXCEPTION_THROWABLES_COUNT`
- `EXCEPTION_THROWABLES_COUNT_NUMBER`
- `EXCEPTION_THROWNCLASS`
- `EXCEPTION_THROWNCLASS_NAME`
- `EXPANSION_SIZE`
- `EXPORTED_PACKAGE`
- `EXPORTING_MODULE`

### F

- `FINALIZABLE_CLASS`
- `FINALIZABLE_CLASS_NAME`
- `FLAG_NAME`
- `FLAG_NEW_VALUE_BOOLEAN`
- `FLAG_NEW_VALUE_NUMBER`
- `FLAG_NEW_VALUE_TEXT`
- `FLAG_OLD_VALUE_BOOLEAN`
- `FLAG_OLD_VALUE_NUMBER`
- `FLAG_OLD_VALUE_TEXT`
- `FLAG_ORIGIN`
- `FLAG_VALUE_BOOLEAN`
- `FLAG_VALUE_NUMBER`
- `FLAG_VALUE_NUMBER_RAW`
- `FLAG_VALUE_TEXT`
- `FULL_COUNT`

### G

- `GC_CAUSE`
- `GC_CLASSSPACE_COMMITTED`
- `GC_CLASSSPACE_RESERVED`
- `GC_CLASSSPACE_USED`
- `GC_DATASPACE_COMMITTED`
- `GC_DATASPACE_RESERVED`
- `GC_DATASPACE_USED`
- `GC_HEAPSPACE_COMMITTED`
- `GC_HEAPSPACE_RESERVED`
- `GC_ID`
- `GC_LONGEST_PAUSE`
- `GC_METASPACE_CAPACITY`
- `GC_METASPACE_COMMITTED`
- `GC_METASPACE_RESERVED`
- `GC_METASPACE_USED`
- `GC_NAME`
- `GC_PAUSE_TARGET`
- `GC_PHASE_NAME`
- `GC_SUM_OF_PAUSES`
- `GC_THRESHOLD`
- `GC_TIME`
- `GC_TIME_RATIO`
- `GC_TIME_REAL`
- `GC_TIME_SYSTEM`
- `GC_TIME_USER`
- `GC_WHEN`

### H

- `HEAP_ADDRESS_SIZE`
- `HEAP_COMPRESSED_OOPS_MODE`
- `HEAP_INITIAL_SIZE`
- `HEAP_MAX_SIZE`
- `HEAP_MIN_SIZE`
- `HEAP_OBJECT_ALIGNMENT`
- `HEAP_TOTAL`
- `HEAP_USE_COMPRESSED_OOPS`
- `HEAP_USED`
- `HW_THREADS`

### I

- `INFLATION_REASON`
- `INITIAL_SIZE`
- `IO_ADDRESS`
- `IO_FILE_BYTES_READ`
- `IO_FILE_BYTES_WRITTEN`
- `IO_FILE_FORCE_METADATA`
- `IO_FILE_READ_EOF`
- `IO_HOST`
- `IO_PATH`
- `IO_PORT`
- `IO_PORT_ON_ADDRESS`
- `IO_SIZE`
- `IO_SOCKET_BYTES_READ`
- `IO_SOCKET_BYTES_WRITTEN`
- `IO_SOCKET_READ_EOS`
- `IO_TIMEOUT`

### J

- `JAVA_ARGUMENTS`
- `JAVA_THREAD`
- `JAVA_THREAD_POSTJDK9`
- `JAVA_THREAD_PREJDK9`
- `JDKAggregators` (see JdkAggregators class)
- `JDKFilters` (see JdkFilters class)
- `JDKTypeIDs` (see JdkTypeIDs class)
- `JMC` (See JmcMessages class)
- `JMC_CORE_ID` (See FlightRecorderPlugin class)
- `JVM_ARGUMENTS`
- `JVM_NAME`
- `JVM_PID`
- `JVM_START_TIME`
- `JVM_SYSTEM`
- `JVM_TOTAL`
- `JVM_USER`
- `JVM_VERSION`

### M

- `MACHINE_TOTAL`
- `METHODS`
- `MONITOR_ADDRESS`
- `MONITOR_CLASS`
- `MONITOR_PREVIOUS_OWNER`

### N

- `NEW_RATIO`
- `NON_NMETHODS_ADAPTORS`
- `NON_NMETHODS_ENTRIES`
- `NON_NMETHODS_UNALLOCATED`
- `NON_NMETHOD_SIZE`
- `NON_PROFILED_METHODS`
- `NON_PROFILED_NMETHODS_ENTRIES`
- `NON_PROFILED_NMETHODS_UNALLOCATED`
- `NON_PROFILED_SIZE`
- `NUMBER_OF_CORES`
- `NUMBER_OF_SOCKETS`

### O

- `OBJECT`
- `OBJECT_CLASS`
- `OBJECT_CLASS_FULLNAME`
- `OLD_COLLECTOR`
- `OLD_OBJECT_ADDRESS`
- `OLD_OBJECT_ARRAY_SIZE`
- `OLD_OBJECT_CLASS`
- `OLD_OBJECT_DESCRIPTION`
- `OPERATION`
- `OTHER_CPU`
- `OTHER_CPU_RATIO`
- `OS_MEMORY_TOTAL`
- `OS_MEMORY_USED`
- `OS_SWITCH_RATE`
- `OS_VERSION`
- `OS_SWITCH_RATE_FREQUENCY`
- `OS_SWITCH_RATE_NUMBER`

### P

- `PARALLEL_GC_THREADS`
- `PARENT_CLASSLOADER`
- `PARENT_CLASSLOADER_STRING`
- `PID`
- `PROFILED_ENTRIES`
- `PROFILED_METHODS`
- `PROFILED_SIZE`
- `PROFILED_UNALLOCATED`

### R

- `REC_SETTING_FOR`
- `REC_SETTING_FOR_ID`
- `REC_SETTING_FOR_NAME`
- `REC_SETTING_NAME`
- `REC_SETTING_VALUE`
- `RECORDING_DESTINATION`
- `RECORDING_DURATION`
- `RECORDING_ID`
- `RECORDING_ID_NUMBER`
- `RECORDING_MAX_AGE`
- `RECORDING_MAX_SIZE`
- `RECORDING_NAME`
- `RECORDING_START`
- `REFERENCE_COUNT`
- `REFERENCE_STATISTICS_COUNT`
- `REFERENCE_STATISTICS_COUNT_NUMBER`
- `REFERENCE_STATISTICS_TYPE`
- `RESERVED_SIZE`
- `RESERVED_TOP`
- `RSS_PEAK`
- `RSS_SIZE`

### S

- `SAFEPOINT`
- `SAMPLE_WEIGHT`
- `SHUTDOWN_REASON`
- `STACK_TRACE_BOTTOM_FRAME`
- `STACK_TRACE_BOTTOM_METHOD`
- `STACK_TRACE_BOTTOM_METHOD_STRING`
- `STACK_TRACE_STRING`
- `STACK_TRACE_TOP_CLASS`
- `STACK_TRACE_TOP_CLASS_STRING`
- `STACK_TRACE_TOP_FRAME`
- `STACK_TRACE_TOP_METHOD`
- `STACK_TRACE_TOP_METHOD_STRING`
- `STACK_TRACE_TOP_PACKAGE`
- `STACK_TRACE_TRUNCATED`
- `SWEEP_FRACTION_INDEX`
- `SWEEP_INDEX`
- `SWEEP_METHOD_FLUSHED`
- `SWEEP_METHOD_RECLAIMED`
- `SWEEP_METHOD_SWEPT`
- `SWEEP_METHOD_ZOMBIFIED`

### T

- `TENURING_THRESHOLD_INITIAL`
- `TENURING_THRESHOLD_MAXIMUM`
- `THREAD_DUMP_RESULT`
- `THREAD_SYSTEM_CPU_LOAD`
- `THREAD_USER_CPU_LOAD`
- `THREADS_ACTIVE_COUNT`
- `THREADS_ACTIVE_COUNT_NUMBER`
- `THREADS_ACCUMULATED_COUNT`
- `THREADS_ACCUMULATED_COUNT_NUMBER`
- `THREADS_DAEMON_COUNT`
- `THREADS_DAEMON_COUNT_NUMBER`
- `THREADS_PEAK_COUNT`
- `THREADS_PEAK_COUNT_NUMBER`
- `TLAB_MAX_SIZE`
- `TLAB_MIN_SIZE`
- `TLAB_REFILL_WASTE_LIMIT`
- `TLAB_SIZE`
- `TOP_ADDRESS`
- `TOTAL_ALLOCATION_SIZE`
- `TOTAL_FINALIZERS_RUN`
- `TOTAL_FINALIZERS_RUN_NUMBER`

### U

- `USES_TLABS`
- `UNALLOCATED`
- `USE_DYNAMIC_GC_THREADS`

### V

- `VIRTUALIZATION_NAME`

### Y

- `YOUNG_COLLECTOR`
- `YOUNG_GENERATION_MAX_SIZE`
- `YOUNG_GENERATION_MIN_SIZE`

---

## Conclusion

The `JdkAttributes` class provides comprehensive access to all JDK Flight Recorder data, enabling sophisticated performance analysis, debugging, and monitoring capabilities. By understanding the available attributes and their relationships, you can:

1. **Identify performance bottlenecks** through hot methods and CPU analysis
2. **Debug memory issues** through allocation and GC analysis
3. **Analyze application behavior** through thread and exception tracking
4. **Monitor system resources** through CPU, memory, and I/O metrics
5. **Optimize JVM configuration** through flag and environment analysis

For more advanced usage patterns and integration with JMC tools, refer to the OpenJDK Mission Control documentation and source code examples in the `org.openjdk.jmc.flightrecorder.jdk` package.
