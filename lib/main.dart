import 'dart:async';

// Flutter 3.50 deprecates this library in favor of a separate package.
// Retain the bundled widgets until the migration is validated.
// ignore: deprecated_member_use
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'telemetry_bridge.dart';
import 'mount_profiles_page.dart';
import 'trip_history_page.dart';
import 'vehicle_profiles_page.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(const RoadtrackApp());
}

class RoadtrackApp extends StatelessWidget {
  const RoadtrackApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'ROADTRACK',
      theme: ThemeData(
        colorScheme: ColorScheme.fromSeed(seedColor: const Color(0xff195c51)),
        useMaterial3: true,
      ),
      home: const RecordingPage(),
    );
  }
}

class RecordingPage extends StatefulWidget {
  const RecordingPage({super.key});

  @override
  State<RecordingPage> createState() => _RecordingPageState();
}

class _RecordingPageState extends State<RecordingPage> {
  final _bridge = TelemetryBridge();
  StreamSubscription<RecordingSnapshot>? _subscription;
  List<SensorCapability> _sensors = const [];
  List<VehicleProfile> _vehicles = const [];
  List<MountProfile> _mounts = const [];
  String? _selectedVehicleId;
  String? _selectedMountId;
  RecordingSnapshot? _snapshot;
  Object? _error;
  bool _loading = true;
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    _subscription = _bridge.recordingEvents.listen(
      (snapshot) {
        if (mounted) {
          setState(() => _snapshot = snapshot);
        }
      },
      onError: (Object error) {
        if (mounted) {
          setState(() => _error = error);
        }
      },
    );
    unawaited(_refresh());
  }

  @override
  void dispose() {
    unawaited(_subscription?.cancel());
    super.dispose();
  }

  Future<void> _refresh() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final results = await Future.wait<Object>([
        _bridge.getCapabilities(),
        _bridge.getRecordingState(),
        _bridge.listVehicles(),
      ]);
      final vehicles = results[2] as List<VehicleProfile>;
      final vehicleId =
          vehicles.any((vehicle) => vehicle.id == _selectedVehicleId)
          ? _selectedVehicleId
          : null;
      final mounts = vehicleId == null
          ? <MountProfile>[]
          : await _bridge.listMounts(vehicleId);
      if (!mounted) return;
      setState(() {
        _sensors = results[0] as List<SensorCapability>;
        _snapshot = results[1] as RecordingSnapshot;
        _vehicles = vehicles;
        _selectedVehicleId = vehicleId;
        _mounts = mounts;
        if (!mounts.any((mount) => mount.id == _selectedMountId))
          _selectedMountId = null;
        _loading = false;
      });
    } on PlatformException catch (error) {
      if (mounted) {
        setState(() {
          _error = '${error.code}: ${error.message ?? 'Native request failed'}';
          _loading = false;
        });
      }
    } on Object catch (error) {
      if (mounted) {
        setState(() {
          _error = error;
          _loading = false;
        });
      }
    }
  }

  Future<void> _start() async {
    MountProfile? selectedMount;
    for (final mount in _mounts) {
      if (mount.id == _selectedMountId) selectedMount = mount;
    }
    final warnings = <String>[
      if (_selectedVehicleId == null) 'No vehicle is selected.',
      if (selectedMount == null)
        'No mount orientation is selected. Vehicle-frame analysis will be unavailable.'
      else if (selectedMount.calibrationQuality == null)
        'This mount has no current stationary calibration. Calibrated analysis may be unavailable.',
    ];
    if (warnings.isNotEmpty) {
      final confirmed = await showDialog<bool>(
        context: context,
        builder: (dialogContext) => AlertDialog(
          title: const Text('Trip setup incomplete'),
          content: Text(
            '${warnings.join('\n\n')}\n\nYou can return to setup or record raw data anyway.',
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(dialogContext).pop(false),
              child: const Text('Return to setup'),
            ),
            FilledButton(
              onPressed: () => Navigator.of(dialogContext).pop(true),
              child: const Text('Record anyway'),
            ),
          ],
        ),
      );
      if (!mounted || confirmed != true) return;
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final granted = await _bridge.requestPermissions();
      if (!granted) {
        throw StateError('Location and notification permissions are required.');
      }
      await _bridge.startTrip(
        vehicleId: _selectedVehicleId,
        mountId: _selectedMountId,
      );
      await _refresh();
    } on PlatformException catch (error) {
      if (mounted) {
        setState(
          () => _error = '${error.code}: ${error.message ?? 'Start failed'}',
        );
      }
    } on Object catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _stop() async {
    final tripId = _snapshot?.tripId;
    if (tripId == null) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await _bridge.stopTrip(tripId);
      await _refresh();
    } on PlatformException catch (error) {
      if (mounted) {
        setState(
          () => _error = '${error.code}: ${error.message ?? 'Stop failed'}',
        );
      }
    } on Object catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _manageVehicles() async {
    final selected = await Navigator.of(context).push<String>(
      MaterialPageRoute<String>(
        builder: (_) => VehicleProfilesScreen(selectedId: _selectedVehicleId),
      ),
    );
    if (!mounted) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final vehicles = await _bridge.listVehicles();
      final nextId = selected == null
          ? _selectedVehicleId
          : selected.isEmpty
          ? null
          : selected;
      final vehicleId = vehicles.any((vehicle) => vehicle.id == nextId)
          ? nextId
          : null;
      final mounts = vehicleId == null
          ? <MountProfile>[]
          : await _bridge.listMounts(vehicleId);
      if (!mounted) return;
      setState(() {
        _vehicles = vehicles;
        if (_selectedVehicleId != vehicleId ||
            !mounts.any((mount) => mount.id == _selectedMountId)) {
          _selectedMountId = null;
        }
        _selectedVehicleId = vehicleId;
        _mounts = mounts;
      });
    } on PlatformException catch (error) {
      if (mounted)
        setState(
          () => _error =
              '${error.code}: ${error.message ?? 'Vehicle request failed'}',
        );
    } on Object catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _manageMounts() async {
    final vehicleId = _selectedVehicleId;
    if (vehicleId == null) return;
    final selected = await Navigator.of(context).push<String>(
      MaterialPageRoute<String>(
        builder: (_) => MountProfilesScreen(
          vehicleId: vehicleId,
          selectedId: _selectedMountId,
        ),
      ),
    );
    if (!mounted) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final mounts = await _bridge.listMounts(vehicleId);
      if (!mounted) return;
      setState(() {
        _mounts = mounts;
        final nextId = selected == null
            ? _selectedMountId
            : selected.isEmpty
            ? null
            : selected;
        _selectedMountId = mounts.any((mount) => mount.id == nextId)
            ? nextId
            : null;
      });
    } on PlatformException catch (error) {
      if (mounted)
        setState(
          () => _error =
              '${error.code}: ${error.message ?? 'Mount request failed'}',
        );
    } on Object catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final snapshot = _snapshot;
    final isRecording =
        snapshot?.state == 'recording' ||
        snapshot?.state == 'starting' ||
        snapshot?.state == 'stopping';
    String vehicleLabel = 'No vehicle selected';
    for (final vehicle in _vehicles) {
      if (vehicle.id == _selectedVehicleId) vehicleLabel = vehicle.name;
    }
    String mountLabel = 'No mount selected';
    for (final mount in _mounts) {
      if (mount.id == _selectedMountId) mountLabel = mount.name;
    }

    return Scaffold(
      appBar: AppBar(
        title: const Text('ROADTRACK'),
        actions: [
          IconButton(
            tooltip: 'Trip history',
            onPressed: () {
              unawaited(
                Navigator.of(context).push(
                  MaterialPageRoute<void>(
                    builder: (_) => const TripHistoryScreen(),
                  ),
                ),
              );
            },
            icon: const Icon(Icons.history),
          ),
          IconButton(
            tooltip: 'Refresh diagnostics',
            onPressed: _loading ? null : _refresh,
            icon: const Icon(Icons.refresh),
          ),
        ],
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : RefreshIndicator(
              onRefresh: _refresh,
              child: ListView(
                padding: const EdgeInsets.all(16),
                children: [
                  if (!isRecording)
                    Card(
                      child: ListTile(
                        title: const Text('Vehicle'),
                        subtitle: Text(vehicleLabel),
                        trailing: TextButton(
                          onPressed: _busy ? null : _manageVehicles,
                          child: const Text('Choose'),
                        ),
                      ),
                    ),
                  if (!isRecording && _selectedVehicleId != null)
                    Card(
                      child: ListTile(
                        title: const Text('Mount'),
                        subtitle: Text(mountLabel),
                        trailing: TextButton(
                          onPressed: _busy ? null : _manageMounts,
                          child: const Text('Choose mount'),
                        ),
                      ),
                    ),
                  _RecordingCard(
                    snapshot: snapshot,
                    busy: _busy,
                    isRecording: isRecording,
                    onStart: _start,
                    onStop: _stop,
                  ),
                  if (_error != null) ...[
                    const SizedBox(height: 12),
                    _ErrorCard(message: _error.toString()),
                  ],
                  const SizedBox(height: 20),
                  Text(
                    'Sensor inventory',
                    style: Theme.of(context).textTheme.titleLarge,
                  ),
                  const SizedBox(height: 8),
                  if (_sensors.isEmpty)
                    const Card(
                      child: ListTile(
                        leading: Icon(Icons.sensors_off),
                        title: Text('No Android sensors were reported'),
                      ),
                    )
                  else
                    ..._sensors.map(
                      (sensor) => _SensorCard(
                        sensor: sensor,
                        measuredHz: snapshot?.ratesHz[sensor.key],
                        registrationState:
                            snapshot?.sensorStates[sensor.key] ??
                            sensor.registrationState,
                      ),
                    ),
                  const SizedBox(height: 12),
                  const Text(
                    'Sampling rates shown during recording are measured from Android sensor timestamps. '
                    'Requested rates are targets, not guarantees. Do not operate the phone while driving.',
                  ),
                ],
              ),
            ),
    );
  }
}

class _RecordingCard extends StatelessWidget {
  const _RecordingCard({
    required this.snapshot,
    required this.busy,
    required this.isRecording,
    required this.onStart,
    required this.onStop,
  });

  final RecordingSnapshot? snapshot;
  final bool busy;
  final bool isRecording;
  final Future<void> Function() onStart;
  final Future<void> Function() onStop;

  @override
  Widget build(BuildContext context) {
    final current = snapshot;
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              'Trip recorder · ${current?.state ?? 'unknown'}',
              style: Theme.of(context).textTheme.titleMedium,
            ),
            const SizedBox(height: 8),
            Text('GPS: ${current?.gpsState ?? 'unknown'}'),
            Text(
              current?.batteryPercent == null
                  ? 'Battery: Not available'
                  : 'Battery: ${current!.batteryPercent}%',
            ),
            Text(
              current?.storageError ??
                  (current?.storageAvailableBytes == null
                      ? 'Storage: Not available'
                      : 'Storage available: ${(current!.storageAvailableBytes! / (1024 * 1024)).toStringAsFixed(0)} MiB'),
            ),
            if (current?.storageLow == true)
              Text(
                'Low storage: less than 256 MiB available. Recording may fail.',
                style: TextStyle(color: Theme.of(context).colorScheme.error),
              ),
            if (isRecording)
              Text(
                current?.liveSpeedMps == null
                    ? 'GPS speed: Not available'
                    : 'GPS speed: ${(current!.liveSpeedMps! * 3.6).toStringAsFixed(1)} km/h',
              ),
            if (isRecording)
              Text(
                current?.liveDurationMs == null
                    ? 'Duration: Not available'
                    : 'Duration: ${_duration(Duration(milliseconds: current!.liveDurationMs!))}',
              ),
            Text('Samples received: ${current?.acceptedSamples ?? 0}'),
            Text('Samples saved: ${current?.savedSamples ?? 0}'),
            Text('Samples dropped: ${current?.droppedSamples ?? 0}'),
            if (current?.error != null)
              Text(
                current!.error!,
                style: TextStyle(color: Theme.of(context).colorScheme.error),
              ),
            const SizedBox(height: 12),
            SizedBox(
              width: double.infinity,
              child: FilledButton.icon(
                onPressed: busy
                    ? null
                    : isRecording
                    ? onStop
                    : onStart,
                icon: Icon(
                  isRecording ? Icons.stop : Icons.fiber_manual_record,
                ),
                label: Text(isRecording ? 'Stop recording' : 'Start trip'),
              ),
            ),
          ],
        ),
      ),
    );
  }

  String _duration(Duration duration) {
    final minutes = (duration.inMinutes % 60).toString().padLeft(2, '0');
    final seconds = (duration.inSeconds % 60).toString().padLeft(2, '0');
    return '${duration.inHours}:$minutes:$seconds';
  }
}

class _SensorCard extends StatelessWidget {
  const _SensorCard({
    required this.sensor,
    required this.measuredHz,
    required this.registrationState,
  });

  final SensorCapability sensor;
  final double? measuredHz;
  final String registrationState;

  @override
  Widget build(BuildContext context) {
    final measured = measuredHz == null
        ? 'Not measured'
        : '${measuredHz!.toStringAsFixed(1)} Hz measured';
    return Card(
      child: ListTile(
        leading: Icon(sensor.available ? Icons.sensors : Icons.sensors_off),
        title: Text(sensor.name),
        subtitle: Text(
          '${sensor.vendor} · type ${sensor.type}\n'
          '$registrationState · requested ${sensor.requestedHz.toStringAsFixed(0)} Hz · $measured\n'
          'Range ${sensor.maxRange} · resolution ${sensor.resolution} · '
          'min delay ${sensor.minDelayUs} µs',
        ),
        isThreeLine: true,
      ),
    );
  }
}

class _ErrorCard extends StatelessWidget {
  const _ErrorCard({required this.message});

  final String message;

  @override
  Widget build(BuildContext context) {
    return Card(
      color: Theme.of(context).colorScheme.errorContainer,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Text(
          message,
          style: TextStyle(
            color: Theme.of(context).colorScheme.onErrorContainer,
          ),
        ),
      ),
    );
  }
}
