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
  });

  final String id;
  final String state;
  final int startedUtcMs;
  final int? durationMs;
  final int acceptedSamples;
  final int savedSamples;
  final int droppedSamples;
  final String? error;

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
    );
  }
}

class TripHistoryPage {
  const TripHistoryPage({required this.trips, required this.hasMore});

  final List<TripHistoryEntry> trips;
  final bool hasMore;

  factory TripHistoryPage.fromMap(Map<Object?, Object?> map) {
    final trips = map['trips']! as List<Object?>;
    return TripHistoryPage(
      trips: trips
          .map((trip) => TripHistoryEntry.fromMap(trip! as Map<Object?, Object?>))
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
    required this.validFixes,
    required this.rejectedFixes,
    required this.gaps,
  });

  final double? distanceM;
  final int coveredDurationMs;
  final double? maxProviderSpeedMps;
  final int validFixes;
  final int rejectedFixes;
  final int gaps;

  factory GnssTripSummary.fromMap(Map<Object?, Object?> map) {
    return GnssTripSummary(
      distanceM: (map['distanceM'] as num?)?.toDouble(),
      coveredDurationMs: map['coveredDurationMs']! as int,
      maxProviderSpeedMps: (map['maxProviderSpeedMps'] as num?)?.toDouble(),
      validFixes: map['validFixes']! as int,
      rejectedFixes: map['rejectedFixes']! as int,
      gaps: map['gaps']! as int,
    );
  }
}

class TelemetryBridge {
  static const _methods = MethodChannel('roadtrack/control/v1');
  static const _events = EventChannel('roadtrack/events/v1');

  Stream<RecordingSnapshot> get recordingEvents => _events
      .receiveBroadcastStream()
      .where((event) => event is Map<Object?, Object?>)
      .map((event) => RecordingSnapshot.fromMap(event as Map<Object?, Object?>));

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

  Future<TripHistoryPage> getTripHistory({TripHistoryEntry? before}) async {
    final result = await _methods.invokeMapMethod<Object?, Object?>(
      'getTripHistory',
      before == null
          ? null
          : <String, Object>{
              'beforeStartedUtcMs': before.startedUtcMs,
              'beforeId': before.id,
            },
    );
    if (result == null) {
      throw StateError('The native trip history is unavailable.');
    }
    return TripHistoryPage.fromMap(result);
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

  Future<String> startTrip() async {
    final tripId = await _methods.invokeMethod<String>('startTrip');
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
