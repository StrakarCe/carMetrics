import 'dart:async';

import 'package:flutter/services.dart';

class SensorCapability {
  const SensorCapability({
    required this.key,
    required this.type,
    required this.name,
    required this.vendor,
    required this.version,
    required this.resolution,
    required this.maxRange,
    required this.powerMa,
    required this.minDelayUs,
    required this.maxDelayUs,
    required this.requestedHz,
    required this.available,
    required this.registrationState,
  });

  final String key;
  final int type;
  final String name;
  final String vendor;
  final int version;
  final double resolution;
  final double maxRange;
  final double powerMa;
  final int minDelayUs;
  final int maxDelayUs;
  final double requestedHz;
  final bool available;
  final String registrationState;

  factory SensorCapability.fromMap(Map<Object?, Object?> map) {
    return SensorCapability(
      key: map['key']! as String,
      type: map['type']! as int,
      name: map['name']! as String,
      vendor: map['vendor']! as String,
      version: map['version']! as int,
      resolution: (map['resolution']! as num).toDouble(),
      maxRange: (map['maxRange']! as num).toDouble(),
      powerMa: (map['powerMa']! as num).toDouble(),
      minDelayUs: map['minDelayUs']! as int,
      maxDelayUs: map['maxDelayUs']! as int,
      requestedHz: (map['requestedHz']! as num).toDouble(),
      available: map['available']! as bool,
      registrationState: map['registrationState']! as String,
    );
  }
}

class RecordingSnapshot {
  const RecordingSnapshot({
    required this.tripId,
    required this.state,
    required this.gpsState,
    required this.acceptedSamples,
    required this.savedSamples,
    required this.droppedSamples,
    required this.ratesHz,
    required this.sensorStates,
    this.liveSpeedMps,
    this.liveDurationMs,
    this.batteryPercent,
    this.storageAvailableBytes,
    this.storageLow,
    this.storageError,
    this.error,
  });

  final String? tripId;
  final String state;
  final String gpsState;
  final int acceptedSamples;
  final int savedSamples;
  final int droppedSamples;
  final Map<String, double> ratesHz;
  final Map<String, String> sensorStates;
  final String? error;
  final double? liveSpeedMps;
  final int? liveDurationMs;
  final int? batteryPercent;
  final int? storageAvailableBytes;
  final bool? storageLow;
  final String? storageError;

  factory RecordingSnapshot.fromMap(Map<Object?, Object?> map) {
    final rawRates = map['ratesHz'];
    final rates = <String, double>{};
    if (rawRates is Map<Object?, Object?>) {
      for (final entry in rawRates.entries) {
        if (entry.value is num) {
          rates[entry.key! as String] = (entry.value! as num).toDouble();
        }
      }
    }
    final rawSensorStates = map['sensorStates'];
    final sensorStates = <String, String>{};
    if (rawSensorStates is Map<Object?, Object?>) {
      for (final entry in rawSensorStates.entries) {
        if (entry.value is String) {
          sensorStates[entry.key! as String] = entry.value! as String;
        }
      }
    }

    return RecordingSnapshot(
      tripId: map['tripId'] as String?,
      state: map['state']! as String,
      gpsState: map['gpsState']! as String,
      acceptedSamples: map['acceptedSamples']! as int,
      savedSamples: map['savedSamples']! as int,
      droppedSamples: map['droppedSamples']! as int,
      ratesHz: rates,
      sensorStates: sensorStates,
      error: map['error'] as String?,
      liveSpeedMps: (map['liveSpeedMps'] as num?)?.toDouble(),
      liveDurationMs: map['liveDurationMs'] as int?,
      batteryPercent: map['batteryPercent'] as int?,
      storageAvailableBytes: map['storageAvailableBytes'] as int?,
      storageLow: map['storageLow'] as bool?,
      storageError: map['storageError'] as String?,
    );
  }
}

class TripHistoryEntry {
  const TripHistoryEntry({
    required this.id,
    required this.state,
    required this.startedUtcMs,
    required this.durationMs,
    required this.acceptedSamples,
    required this.savedSamples,
    required this.droppedSamples,
    required this.error,
    this.vehicleName,
    this.vehicleKind,
  });

  final String id;
  final String state;
  final int startedUtcMs;
  final int? durationMs;
  final int acceptedSamples;
  final int savedSamples;
  final int droppedSamples;
  final String? error;
  final String? vehicleName;
  final String? vehicleKind;

  factory TripHistoryEntry.fromMap(Map<Object?, Object?> map) {
    return TripHistoryEntry(
      id: map['id']! as String,
      state: map['state']! as String,
      startedUtcMs: map['startedUtcMs']! as int,
      durationMs: map['durationMs'] as int?,
      acceptedSamples: map['acceptedSamples']! as int,
      savedSamples: map['savedSamples']! as int,
      droppedSamples: map['droppedSamples']! as int,
      error: map['error'] as String?,
      vehicleName: map['vehicleName'] as String?,
      vehicleKind: map['vehicleKind'] as String?,
    );
  }
}

class VehicleProfile {
  const VehicleProfile({
    required this.id,
    required this.name,
    required this.kind,
    required this.createdUtcMs,
  });

  final String id;
  final String name;
  final String kind;
  final int createdUtcMs;

  factory VehicleProfile.fromMap(Map<Object?, Object?> map) {
    return VehicleProfile(
      id: map['id']! as String,
      name: map['name']! as String,
      kind: map['kind']! as String,
      createdUtcMs: map['createdUtcMs']! as int,
    );
  }
}

class MountProfile {
  const MountProfile({
    required this.id,
    required this.vehicleId,
    required this.name,
    required this.quaternion,
    required this.createdUtcMs,
    this.calibrationQuality,
    this.calibrationSampleCount,
    this.calibrationCreatedUtcMs,
  });

  final String id;
  final String vehicleId;
  final String name;
  final List<double> quaternion;
  final int createdUtcMs;
  final double? calibrationQuality;
  final int? calibrationSampleCount;
  final int? calibrationCreatedUtcMs;

  factory MountProfile.fromMap(Map<Object?, Object?> map) {
    final components = map['quaternion']! as List<Object?>;
    if (components.length != 4) {
      throw StateError('The native mount orientation is invalid.');
    }
    return MountProfile(
      id: map['id']! as String,
      vehicleId: map['vehicleId']! as String,
      name: map['name']! as String,
      quaternion: components
          .map((value) => (value! as num).toDouble())
          .toList(growable: false),
      createdUtcMs: map['createdUtcMs']! as int,
      calibrationQuality: (map['calibrationQuality'] as num?)?.toDouble(),
      calibrationSampleCount: map['calibrationSampleCount'] as int?,
      calibrationCreatedUtcMs: map['calibrationCreatedUtcMs'] as int?,
    );
  }
}

class CalibrationAttempt {
  const CalibrationAttempt({
    required this.accepted,
    required this.sampleCount,
    required this.quality,
    this.reason,
    this.accelerationDeviation,
    this.gyroscopeDeviation,
  });

  final bool accepted;
  final int sampleCount;
  final double quality;
  final String? reason;
  final double? accelerationDeviation;
  final double? gyroscopeDeviation;

  factory CalibrationAttempt.fromMap(Map<Object?, Object?> map) =>
      CalibrationAttempt(
        accepted: map['accepted']! as bool,
        sampleCount: map['sampleCount']! as int,
        quality: (map['quality']! as num).toDouble(),
        reason: map['reason'] as String?,
        accelerationDeviation: (map['accelerationDeviation'] as num?)
            ?.toDouble(),
        gyroscopeDeviation: (map['gyroscopeDeviation'] as num?)?.toDouble(),
      );
}

class TripHistoryPage {
  const TripHistoryPage({required this.trips, required this.hasMore});

  final List<TripHistoryEntry> trips;
  final bool hasMore;

  factory TripHistoryPage.fromMap(Map<Object?, Object?> map) {
    final trips = map['trips']! as List<Object?>;
    return TripHistoryPage(
      trips: trips
          .map(
            (trip) => TripHistoryEntry.fromMap(trip! as Map<Object?, Object?>),
          )
          .toList(growable: false),
      hasMore: map['hasMore']! as bool,
    );
  }
}

class GnssTripSummary {
  const GnssTripSummary({
    required this.distanceM,
    required this.coveredDurationMs,
    required this.maxProviderSpeedMps,
    required this.meanCoveredSpeedMps,
    required this.stoppedDurationMs,
    required this.speedCoveredDurationMs,
    required this.ascentM,
    required this.descentM,
    required this.altitudeCoveredDurationMs,
    required this.validFixes,
    required this.rejectedFixes,
    required this.gaps,
  });

  final double? distanceM;
  final int coveredDurationMs;
  final double? maxProviderSpeedMps;
  final double? meanCoveredSpeedMps;
  final int? stoppedDurationMs;
  final int speedCoveredDurationMs;
  final double? ascentM;
  final double? descentM;
  final int altitudeCoveredDurationMs;
  final int validFixes;
  final int rejectedFixes;
  final int gaps;

  factory GnssTripSummary.fromMap(Map<Object?, Object?> map) {
    return GnssTripSummary(
      distanceM: (map['distanceM'] as num?)?.toDouble(),
      coveredDurationMs: map['coveredDurationMs']! as int,
      maxProviderSpeedMps: (map['maxProviderSpeedMps'] as num?)?.toDouble(),
      meanCoveredSpeedMps: (map['meanCoveredSpeedMps'] as num?)?.toDouble(),
      stoppedDurationMs: map['stoppedDurationMs'] as int?,
      speedCoveredDurationMs: map['speedCoveredDurationMs']! as int,
      ascentM: (map['ascentM'] as num?)?.toDouble(),
      descentM: (map['descentM'] as num?)?.toDouble(),
      altitudeCoveredDurationMs: map['altitudeCoveredDurationMs']! as int,
      validFixes: map['validFixes']! as int,
      rejectedFixes: map['rejectedFixes']! as int,
      gaps: map['gaps']! as int,
    );
  }
}

class LeanTripSummary {
  const LeanTripSummary({
    required this.reason,
    this.accelerometerKey,
    this.gravityKey,
    this.gyroscopeKey,
    this.maxAbsoluteDegrees,
    this.peakQuality,
    this.validSamples,
    this.rejectedSamples,
    this.gaps,
  });

  final String? reason;
  final String? accelerometerKey;
  final String? gravityKey;
  final String? gyroscopeKey;
  final double? maxAbsoluteDegrees;
  final double? peakQuality;
  final int? validSamples;
  final int? rejectedSamples;
  final int? gaps;

  factory LeanTripSummary.fromMap(Map<Object?, Object?> map) => LeanTripSummary(
    reason: map['reason'] as String?,
    accelerometerKey: map['accelerometerKey'] as String?,
    gravityKey: map['gravityKey'] as String?,
    gyroscopeKey: map['gyroscopeKey'] as String?,
    maxAbsoluteDegrees: (map['maxAbsoluteDegrees'] as num?)?.toDouble(),
    peakQuality: (map['peakQuality'] as num?)?.toDouble(),
    validSamples: map['validSamples'] as int?,
    rejectedSamples: map['rejectedSamples'] as int?,
    gaps: map['gaps'] as int?,
  );
}

class TimelineEntry {
  const TimelineEntry({
    required this.elapsedNs,
    required this.offsetNs,
    required this.source,
    required this.id,
    this.sensorKey,
    this.sensorType,
    this.x,
    this.y,
    this.z,
    this.latitude,
    this.longitude,
    this.speedMps,
    this.accuracy,
  });

  final int elapsedNs;
  final int offsetNs;
  final int source;
  final int id;
  final String? sensorKey;
  final int? sensorType;
  final double? x;
  final double? y;
  final double? z;
  final double? latitude;
  final double? longitude;
  final double? speedMps;
  final double? accuracy;

  factory TimelineEntry.fromMap(Map<Object?, Object?> map) => TimelineEntry(
    elapsedNs: map['elapsedNs']! as int,
    offsetNs: map['offsetNs']! as int,
    source: map['source']! as int,
    id: map['id']! as int,
    sensorKey: map['sensorKey'] as String?,
    sensorType: map['sensorType'] as int?,
    x: (map['x'] as num?)?.toDouble(),
    y: (map['y'] as num?)?.toDouble(),
    z: (map['z'] as num?)?.toDouble(),
    latitude: (map['latitude'] as num?)?.toDouble(),
    longitude: (map['longitude'] as num?)?.toDouble(),
    speedMps: (map['speedMps'] as num?)?.toDouble(),
    accuracy: (map['accuracy'] as num?)?.toDouble(),
  );
}

class TripTimelinePage {
  const TripTimelinePage({required this.rows, required this.hasMore});

  final List<TimelineEntry> rows;
  final bool hasMore;

  factory TripTimelinePage.fromMap(Map<Object?, Object?> map) =>
      TripTimelinePage(
        rows: (map['rows']! as List<Object?>)
            .map((row) => TimelineEntry.fromMap(row! as Map<Object?, Object?>))
            .toList(growable: false),
        hasMore: map['hasMore']! as bool,
      );
}

class MotionTripSummary {
  const MotionTripSummary({
    required this.reason,
    required this.accelerometerKey,
    required this.gravityKey,
    required this.hasCalibration,
    required this.validSamples,
    required this.rejectedSamples,
    required this.maxAccelerationG,
    required this.maxBrakingG,
    required this.maxLateralG,
    required this.maxVerticalG,
    required this.maxTotalG,
    required this.accelerationEvents,
    required this.brakingEvents,
  });

  final String? reason;
  final String? accelerometerKey;
  final String? gravityKey;
  final bool hasCalibration;
  final int? validSamples;
  final int? rejectedSamples;
  final double? maxAccelerationG;
  final double? maxBrakingG;
  final double? maxLateralG;
  final double? maxVerticalG;
  final double? maxTotalG;
  final int? accelerationEvents;
  final int? brakingEvents;

  factory MotionTripSummary.fromMap(Map<Object?, Object?> map) =>
      MotionTripSummary(
        reason: map['reason'] as String?,
        accelerometerKey: map['accelerometerKey'] as String?,
        gravityKey: map['gravityKey'] as String?,
        hasCalibration: map['hasCalibration']! as bool,
        validSamples: map['validSamples'] as int?,
        rejectedSamples: map['rejectedSamples'] as int?,
        maxAccelerationG: (map['maxAccelerationG'] as num?)?.toDouble(),
        maxBrakingG: (map['maxBrakingG'] as num?)?.toDouble(),
        maxLateralG: (map['maxLateralG'] as num?)?.toDouble(),
        maxVerticalG: (map['maxVerticalG'] as num?)?.toDouble(),
        maxTotalG: (map['maxTotalG'] as num?)?.toDouble(),
        accelerationEvents: map['accelerationEvents'] as int?,
        brakingEvents: map['brakingEvents'] as int?,
      );
}

class GpxExportResult {
  const GpxExportResult({
    required this.cancelled,
    this.writtenPoints,
    this.skippedPoints,
  });

  final bool cancelled;
  final int? writtenPoints;
  final int? skippedPoints;

  factory GpxExportResult.fromMap(Map<Object?, Object?> map) {
    final cancelled = map['cancelled']! as bool;
    return GpxExportResult(
      cancelled: cancelled,
      writtenPoints: cancelled ? null : map['writtenPoints']! as int,
      skippedPoints: cancelled ? null : map['skippedPoints']! as int,
    );
  }
}

class RecordExportResult {
  const RecordExportResult({required this.cancelled, this.writtenRows});

  final bool cancelled;
  final int? writtenRows;

  factory RecordExportResult.fromMap(Map<Object?, Object?> map) {
    final cancelled = map['cancelled']! as bool;
    return RecordExportResult(
      cancelled: cancelled,
      writtenRows: cancelled ? null : map['writtenRows']! as int,
    );
  }
}

class ArchiveExportResult {
  const ArchiveExportResult({
    required this.cancelled,
    this.writtenRows,
    this.writtenPoints,
    this.skippedPoints,
  });

  final bool cancelled;
  final int? writtenRows;
  final int? writtenPoints;
  final int? skippedPoints;

  factory ArchiveExportResult.fromMap(Map<Object?, Object?> map) {
    final cancelled = map['cancelled']! as bool;
    return ArchiveExportResult(
      cancelled: cancelled,
      writtenRows: cancelled ? null : map['writtenRows']! as int,
      writtenPoints: cancelled ? null : map['writtenPoints']! as int,
      skippedPoints: cancelled ? null : map['skippedPoints']! as int,
    );
  }
}

class TelemetryBridge {
  static const _methods = MethodChannel('roadtrack/control/v1');
  static const _events = EventChannel('roadtrack/events/v1');

  Stream<RecordingSnapshot> get recordingEvents => _events
      .receiveBroadcastStream()
      .where((event) => event is Map<Object?, Object?>)
      .map(
        (event) => RecordingSnapshot.fromMap(event as Map<Object?, Object?>),
      );

  Future<List<SensorCapability>> getCapabilities() async {
    final result = await _methods.invokeListMethod<Object?>('getCapabilities');
    return (result ?? const <Object?>[])
        .whereType<Map<Object?, Object?>>()
        .map(SensorCapability.fromMap)
        .toList(growable: false);
  }

  Future<bool> requestPermissions() async {
    return await _methods.invokeMethod<bool>('requestPermissions') ?? false;
  }

  Future<RecordingSnapshot> getRecordingState() async {
    final result = await _methods.invokeMapMethod<Object?, Object?>(
      'getRecordingState',
    );
    if (result == null) {
      throw StateError('The native recording state is unavailable.');
    }
    return RecordingSnapshot.fromMap(result);
  }

  Future<TripHistoryPage> getTripHistory({
    TripHistoryEntry? before,
    String? search,
  }) async {
    final arguments = <String, Object>{
      if (before != null) 'beforeStartedUtcMs': before.startedUtcMs,
      if (before != null) 'beforeId': before.id,
      if (search != null && search.isNotEmpty) 'search': search,
    };
    final result = await _methods.invokeMapMethod<Object?, Object?>(
      'getTripHistory',
      arguments.isEmpty ? null : arguments,
    );
    if (result == null) {
      throw StateError('The native trip history is unavailable.');
    }
    return TripHistoryPage.fromMap(result);
  }

  Future<void> deleteTrip(String tripId) async {
    await _methods.invokeMethod<void>('deleteTrip', {'tripId': tripId});
  }

  Future<GnssTripSummary> getGnssSummary(String tripId) async {
    final result = await _methods.invokeMapMethod<Object?, Object?>(
      'getGnssSummary',
      <String, Object>{'tripId': tripId},
    );
    if (result == null) {
      throw StateError('The native GNSS summary is unavailable.');
    }
    return GnssTripSummary.fromMap(result);
  }

  Future<MotionTripSummary> getMotionSummary(String tripId) async {
    final result = await _methods.invokeMapMethod<Object?, Object?>(
      'getMotionSummary',
      <String, Object>{'tripId': tripId},
    );
    if (result == null) {
      throw StateError('The native motion summary is unavailable.');
    }
    return MotionTripSummary.fromMap(result);
  }

  Future<LeanTripSummary> getLeanSummary(String tripId) async {
    final result = await _methods.invokeMapMethod<Object?, Object?>(
      'getLeanSummary',
      <String, Object>{'tripId': tripId},
    );
    if (result == null) {
      throw StateError('The native lean estimate is unavailable.');
    }
    return LeanTripSummary.fromMap(result);
  }

  Future<TripTimelinePage> getTripTimeline(
    String tripId, {
    TimelineEntry? after,
    bool gpsOnly = false,
  }) async {
    final result = await _methods.invokeMapMethod<Object?, Object?>(
      gpsOnly ? 'getTripGpsTrack' : 'getTripTimeline',
      <String, Object>{
        'tripId': tripId,
        if (after != null) ...{
          'afterElapsedNs': after.elapsedNs,
          'afterSource': after.source,
          'afterId': after.id,
        },
      },
    );
    if (result == null) {
      throw StateError('The native trip timeline is unavailable.');
    }
    return TripTimelinePage.fromMap(result);
  }

  Future<GpxExportResult> exportGpx(String tripId) async {
    final result = await _methods.invokeMapMethod<Object?, Object?>(
      'exportGpx',
      <String, Object>{'tripId': tripId},
    );
    if (result == null) {
      throw StateError('The native GPX export result is unavailable.');
    }
    return GpxExportResult.fromMap(result);
  }

  Future<RecordExportResult> exportCsv(String tripId) async {
    final result = await _methods.invokeMapMethod<Object?, Object?>(
      'exportCsv',
      <String, Object>{'tripId': tripId},
    );
    if (result == null) {
      throw StateError('The native CSV export result is unavailable.');
    }
    return RecordExportResult.fromMap(result);
  }

  Future<RecordExportResult> exportJson(String tripId) async {
    final result = await _methods.invokeMapMethod<Object?, Object?>(
      'exportJson',
      <String, Object>{'tripId': tripId},
    );
    if (result == null) {
      throw StateError('The native JSON export result is unavailable.');
    }
    return RecordExportResult.fromMap(result);
  }

  Future<ArchiveExportResult> exportArchive(String tripId) async {
    final result = await _methods.invokeMapMethod<Object?, Object?>(
      'exportArchive',
      <String, Object>{'tripId': tripId},
    );
    if (result == null) {
      throw StateError('The native archive export result is unavailable.');
    }
    return ArchiveExportResult.fromMap(result);
  }

  Future<List<VehicleProfile>> listVehicles() async {
    final result = await _methods.invokeListMethod<Object?>('listVehicles');
    if (result == null) {
      throw StateError('The native vehicle list is unavailable.');
    }
    return result
        .map((item) => VehicleProfile.fromMap(item! as Map<Object?, Object?>))
        .toList(growable: false);
  }

  Future<String> saveVehicle({
    String? id,
    required String name,
    required String kind,
  }) async {
    final savedId = await _methods.invokeMethod<String>(
      'saveVehicle',
      <String, Object>{if (id != null) 'id': id, 'name': name, 'kind': kind},
    );
    if (savedId == null || savedId.isEmpty) {
      throw StateError('Native storage did not return a vehicle identifier.');
    }
    return savedId;
  }

  Future<void> deleteVehicle(String id) async {
    await _methods.invokeMethod<void>('deleteVehicle', <String, Object>{
      'id': id,
    });
  }

  Future<List<MountProfile>> listMounts(String vehicleId) async {
    final result = await _methods.invokeListMethod<Object?>(
      'listMounts',
      <String, Object>{'vehicleId': vehicleId},
    );
    if (result == null) {
      throw StateError('The native mount list is unavailable.');
    }
    return result
        .map((item) => MountProfile.fromMap(item! as Map<Object?, Object?>))
        .toList(growable: false);
  }

  Future<String> saveMount({
    String? id,
    required String vehicleId,
    required String name,
    required List<double> quaternion,
  }) async {
    final savedId = await _methods.invokeMethod<String>(
      'saveMount',
      <String, Object>{
        if (id != null) 'id': id,
        'vehicleId': vehicleId,
        'name': name,
        'quaternion': quaternion,
      },
    );
    if (savedId == null || savedId.isEmpty) {
      throw StateError('Native storage did not return a mount identifier.');
    }
    return savedId;
  }

  Future<void> deleteMount(String id) async {
    await _methods.invokeMethod<void>('deleteMount', <String, Object>{
      'id': id,
    });
  }

  Future<CalibrationAttempt> calibrateMount(String id) async {
    final result = await _methods.invokeMapMethod<Object?, Object?>(
      'calibrateMount',
      <String, Object>{'id': id},
    );
    if (result == null) {
      throw StateError('The native calibration result is unavailable.');
    }
    return CalibrationAttempt.fromMap(result);
  }

  Future<String> startTrip({String? vehicleId, String? mountId}) async {
    final tripId = await _methods.invokeMethod<String>(
      'startTrip',
      vehicleId == null && mountId == null
          ? null
          : <String, Object>{
              if (vehicleId != null) 'vehicleId': vehicleId,
              if (mountId != null) 'mountId': mountId,
            },
    );
    if (tripId == null || tripId.isEmpty) {
      throw StateError('Native acquisition did not return a trip identifier.');
    }
    return tripId;
  }

  Future<void> stopTrip(String tripId) async {
    await _methods.invokeMethod<void>('stopTrip', <String, Object>{
      'tripId': tripId,
    });
  }
}
