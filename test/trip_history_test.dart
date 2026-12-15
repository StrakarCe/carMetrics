// ignore: deprecated_member_use
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:roadtrack/telemetry_bridge.dart';
import 'package:roadtrack/trip_gnss_page.dart';
import 'package:roadtrack/trip_history_page.dart';
import 'package:roadtrack/trip_motion_page.dart';
import 'package:roadtrack/trip_lean_page.dart';
import 'package:roadtrack/trip_timeline_page.dart';
import 'package:roadtrack/trip_track_page.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('roadtrack/control/v1');
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;

  tearDown(() {
    messenger.setMockMethodCallHandler(channel, null);
  });

  testWidgets('loads another page using the last trip cursor', (tester) async {
    final calls = <MethodCall>[];
    messenger.setMockMethodCallHandler(channel, (call) async {
      calls.add(call);
      return <String, Object>{
        'trips': [
          <String, Object?>{
            'id': calls.length == 1 ? 'b' : 'a',
            'state': 'completed',
            'startedUtcMs': 1000000000000,
            'durationMs': 5000,
            'acceptedSamples': 2,
            'savedSamples': 2,
            'droppedSamples': 0,
            'error': null,
            'vehicleName': 'Roadster',
            'vehicleKind': 'car',
          },
        ],
        'hasMore': calls.length == 1,
      };
    });

    await tester.pumpWidget(const MaterialApp(home: TripHistoryScreen()));
    await tester.pumpAndSettle();
    expect(find.text('Load more'), findsOneWidget);
    await tester.tap(find.text('Load more'));
    await tester.pumpAndSettle();

    expect(calls, hasLength(2));
    expect(calls.last.arguments, {
      'beforeStartedUtcMs': 1000000000000,
      'beforeId': 'b',
    });
    expect(find.textContaining('saved: 2'), findsNWidgets(2));
    expect(find.textContaining('Vehicle: Roadster (car)'), findsNWidgets(2));
    expect(find.text('Load more'), findsNothing);
  });

  testWidgets('filters history across pages and can clear the filter', (
    tester,
  ) async {
    final calls = <MethodCall>[];
    messenger.setMockMethodCallHandler(channel, (call) async {
      expect(call.method, 'getTripHistory');
      calls.add(call);
      final args = call.arguments as Map<Object?, Object?>?;
      final isFiltered = args?['search'] == 'Bike';
      final isNext = args?['beforeId'] == 'b';
      return <String, Object>{
        'trips': [
          <String, Object?>{
            'id': isNext ? 'a' : 'b',
            'state': 'completed',
            'startedUtcMs': 1000000000000,
            'durationMs': 5000,
            'acceptedSamples': 2,
            'savedSamples': 2,
            'droppedSamples': 0,
            'error': null,
            'vehicleName': isFiltered ? 'Bike' : 'Car',
            'vehicleKind': 'car',
          },
        ],
        'hasMore': isFiltered && !isNext,
      };
    });
    await tester.pumpWidget(const MaterialApp(home: TripHistoryScreen()));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField), ' Bike ');
    await tester.tap(find.byTooltip('Search trips'));
    await tester.pumpAndSettle();
    expect(calls.last.arguments, {'search': 'Bike'});
    await tester.tap(find.text('Load more'));
    await tester.pumpAndSettle();
    expect(calls.last.arguments, {
      'search': 'Bike',
      'beforeStartedUtcMs': 1000000000000,
      'beforeId': 'b',
    });
    await tester.enterText(find.byType(TextField), '');
    await tester.tap(find.byTooltip('Search trips'));
    await tester.pumpAndSettle();
    expect(calls.last.arguments, isNull);
    expect(find.textContaining('Vehicle: Car'), findsOneWidget);
  });

  testWidgets('deletes a finished trip only after confirmation', (
    tester,
  ) async {
    var deleteCalls = 0;
    messenger.setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'deleteTrip') {
        expect(call.arguments, {'tripId': 'trip-1'});
        deleteCalls++;
        return null;
      }
      expect(call.method, 'getTripHistory');
      return <String, Object>{
        'trips': [
          <String, Object?>{
            'id': 'trip-1',
            'state': 'completed',
            'startedUtcMs': 1000000000000,
            'durationMs': 5000,
            'acceptedSamples': 2,
            'savedSamples': 2,
            'droppedSamples': 0,
            'error': null,
          },
        ],
        'hasMore': false,
      };
    });

    await tester.pumpWidget(const MaterialApp(home: TripHistoryScreen()));
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('Delete trip'));
    await tester.pumpAndSettle();
    expect(find.textContaining('cannot be undone'), findsOneWidget);
    await tester.tap(find.text('Cancel'));
    await tester.pumpAndSettle();
    expect(deleteCalls, 0);
    await tester.tap(find.byTooltip('Delete trip'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Delete trip').last);
    await tester.pumpAndSettle();
    expect(deleteCalls, 1);
    expect(find.text('No recorded trips'), findsOneWidget);
  });

  testWidgets('does not offer deletion for a recording trip', (tester) async {
    messenger.setMockMethodCallHandler(
      channel,
      (_) async => <String, Object>{
        'trips': [
          <String, Object?>{
            'id': 'active',
            'state': 'recording',
            'startedUtcMs': 1000000000000,
            'durationMs': null,
            'acceptedSamples': 2,
            'savedSamples': 2,
            'droppedSamples': 0,
            'error': null,
          },
        ],
        'hasMore': false,
      },
    );
    await tester.pumpWidget(const MaterialApp(home: TripHistoryScreen()));
    await tester.pumpAndSettle();
    expect(
      tester
          .widget<IconButton>(
            find.byWidgetPredicate(
              (widget) =>
                  widget is IconButton && widget.tooltip == 'Delete trip',
            ),
          )
          .onPressed,
      isNull,
    );
  });

  testWidgets('keeps a trip and shows native deletion errors', (tester) async {
    messenger.setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'deleteTrip') {
        throw PlatformException(
          code: 'trip_active',
          message: 'Stop the trip first.',
        );
      }
      return <String, Object>{
        'trips': [
          <String, Object?>{
            'id': 'trip-1',
            'state': 'completed',
            'startedUtcMs': 1000000000000,
            'durationMs': 5000,
            'acceptedSamples': 2,
            'savedSamples': 2,
            'droppedSamples': 0,
            'error': null,
          },
        ],
        'hasMore': false,
      };
    });
    await tester.pumpWidget(const MaterialApp(home: TripHistoryScreen()));
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('Delete trip'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Delete trip').last);
    await tester.pumpAndSettle();
    expect(find.textContaining('trip_active'), findsOneWidget);
    expect(find.textContaining('saved: 2'), findsOneWidget);
  });

  testWidgets('shows an explicit error when history is unavailable', (
    tester,
  ) async {
    messenger.setMockMethodCallHandler(channel, (_) async => null);

    await tester.pumpWidget(const MaterialApp(home: TripHistoryScreen()));
    await tester.pumpAndSettle();

    expect(
      find.textContaining('native trip history is unavailable'),
      findsOneWidget,
    );
    expect(find.text('No recorded trips'), findsNothing);
  });

  testWidgets('shows unavailable GNSS values without inventing zero', (
    tester,
  ) async {
    messenger.setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'getTripHistory') {
        return <String, Object>{
          'trips': [
            <String, Object?>{
              'id': 'trip-1',
              'state': 'completed',
              'startedUtcMs': 1000000000000,
              'durationMs': 5000,
              'acceptedSamples': 2,
              'savedSamples': 2,
              'droppedSamples': 0,
              'error': null,
            },
          ],
          'hasMore': false,
        };
      }
      if (call.method == 'getMotionSummary') {
        return <String, Object?>{
          'reason': 'No mount orientation was saved for this trip.',
          'hasCalibration': false,
        };
      }
      expect(call.method, 'getGnssSummary');
      expect(call.arguments, {'tripId': 'trip-1'});
      return <String, Object?>{
        'distanceM': null,
        'coveredDurationMs': 0,
        'maxProviderSpeedMps': null,
        'speedCoveredDurationMs': 0,
        'altitudeCoveredDurationMs': 0,
        'validFixes': 1,
        'rejectedFixes': 1,
        'gaps': 1,
      };
    });

    await tester.pumpWidget(const MaterialApp(home: TripHistoryScreen()));
    await tester.pumpAndSettle();
    await tester.tap(find.textContaining('Samples received:'));
    await tester.pumpAndSettle();

    expect(find.text('GNSS summary'), findsOneWidget);
    expect(find.text('Not available'), findsNWidgets(6));
    expect(find.text('0.00 km'), findsNothing);
    await tester.tap(find.byTooltip('Motion analysis'));
    await tester.pumpAndSettle();
    expect(
      find.text('No mount orientation was saved for this trip.'),
      findsOneWidget,
    );
  });

  testWidgets('shows estimated GNSS mean speed and classified stopped time', (
    tester,
  ) async {
    messenger.setMockMethodCallHandler(
      channel,
      (_) async => <String, Object?>{
        'distanceM': 100.0,
        'coveredDurationMs': 10000,
        'maxProviderSpeedMps': 12.0,
        'meanCoveredSpeedMps': 10.0,
        'stoppedDurationMs': 2000,
        'speedCoveredDurationMs': 5000,
        'ascentM': 23.0,
        'descentM': 12.0,
        'altitudeCoveredDurationMs': 7000,
        'validFixes': 5,
        'rejectedFixes': 0,
        'gaps': 0,
      },
    );
    await tester.pumpWidget(
      const MaterialApp(
        home: TripGnssScreen(
          trip: TripHistoryEntry(
            id: 'trip-1',
            state: 'completed',
            startedUtcMs: 1000,
            durationMs: null,
            acceptedSamples: 0,
            savedSamples: 0,
            droppedSamples: 0,
            error: null,
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('36.0 km/h'), findsOneWidget);
    expect(find.text('2 s'), findsOneWidget);
    expect(find.text('5 s'), findsOneWidget);
    expect(find.text('23 m'), findsOneWidget);
    expect(find.text('12 m'), findsOneWidget);
    expect(find.text('7 s'), findsOneWidget);
  });

  testWidgets('exports GPX, CSV, JSON and ZIP from the menu', (tester) async {
    var csvExported = false;
    messenger.setMockMethodCallHandler(channel, (call) async {
      expect(call.arguments, {'tripId': 'trip-1'});
      if (call.method == 'exportCsv') {
        csvExported = true;
        return <String, Object>{'cancelled': false, 'writtenRows': 17};
      }
      if (call.method == 'exportGpx') {
        return <String, Object>{
          'cancelled': false,
          'writtenPoints': 12,
          'skippedPoints': 1,
        };
      }
      if (call.method == 'exportJson') {
        return <String, Object>{'cancelled': false, 'writtenRows': 17};
      }
      if (call.method == 'exportArchive') {
        return <String, Object>{
          'cancelled': false,
          'writtenRows': 17,
          'writtenPoints': 12,
          'skippedPoints': 1,
        };
      }
      expect(call.method, 'getGnssSummary');
      return <String, Object?>{
        'distanceM': null,
        'coveredDurationMs': 0,
        'maxProviderSpeedMps': null,
        'speedCoveredDurationMs': 0,
        'altitudeCoveredDurationMs': 0,
        'validFixes': 1,
        'rejectedFixes': 0,
        'gaps': 0,
      };
    });

    await tester.pumpWidget(
      const MaterialApp(
        home: TripGnssScreen(
          trip: TripHistoryEntry(
            id: 'trip-1',
            state: 'completed',
            startedUtcMs: 1000,
            durationMs: null,
            acceptedSamples: 0,
            savedSamples: 0,
            droppedSamples: 0,
            error: null,
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('Export'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Export GPX'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 300));
    expect(
      find.textContaining('12 points; 1 invalid points skipped'),
      findsOneWidget,
    );
    await tester.pump(const Duration(seconds: 5));
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('Export'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Export CSV'));
    await tester.pumpAndSettle();
    expect(csvExported, isTrue);
    await tester.pump(const Duration(seconds: 5));
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('Export'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Export JSON'));
    await tester.pumpAndSettle();
    expect(find.text('JSON saved: 17 rows.'), findsOneWidget);
    await tester.pump(const Duration(seconds: 5));
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('Export'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Export ZIP'));
    await tester.pumpAndSettle();
    expect(
      find.textContaining('ZIP saved: 17 rows, 12 points'),
      findsOneWidget,
    );
  });

  test('GPX picker cancellation is not treated as an export', () async {
    messenger.setMockMethodCallHandler(
      channel,
      (_) async => {'cancelled': true},
    );
    final result = await TelemetryBridge().exportGpx('trip-1');
    expect(result.cancelled, isTrue);
    expect(result.writtenPoints, isNull);
    expect(result.skippedPoints, isNull);
  });

  test('CSV picker cancellation is not treated as an export', () async {
    messenger.setMockMethodCallHandler(
      channel,
      (_) async => {'cancelled': true},
    );
    final result = await TelemetryBridge().exportCsv('trip-1');
    expect(result.cancelled, isTrue);
    expect(result.writtenRows, isNull);
  });

  testWidgets(
    'motion analysis reports missing orientation without fabricating metrics',
    (tester) async {
      messenger.setMockMethodCallHandler(channel, (call) async {
        expect(call.method, 'getMotionSummary');
        expect(call.arguments, {'tripId': 'trip-1'});
        return <String, Object?>{
          'reason': 'No mount orientation was saved for this trip.',
          'hasCalibration': false,
        };
      });
      await tester.pumpWidget(
        const MaterialApp(home: TripMotionScreen(tripId: 'trip-1')),
      );
      await tester.pumpAndSettle();
      expect(
        find.text('No mount orientation was saved for this trip.'),
        findsOneWidget,
      );
      expect(find.text('0.00 g'), findsNothing);
    },
  );

  testWidgets('motion analysis shows computed values and explicit limits', (
    tester,
  ) async {
    messenger.setMockMethodCallHandler(channel, (call) async {
      expect(call.method, 'getMotionSummary');
      return <String, Object?>{
        'reason': null,
        'accelerometerKey': 'accelerometer',
        'gravityKey': 'gravity',
        'hasCalibration': true,
        'validSamples': 120,
        'rejectedSamples': 2,
        'maxAccelerationG': 0.3,
        'maxBrakingG': 0.2,
        'maxLateralG': 0.4,
        'maxVerticalG': 0.75,
        'maxTotalG': 0.5,
        'accelerationEvents': 1,
        'brakingEvents': 0,
      };
    });
    await tester.pumpWidget(
      const MaterialApp(home: TripMotionScreen(tripId: 'trip-1')),
    );
    await tester.pumpAndSettle();
    expect(find.text('0.30 g'), findsOneWidget);
    expect(find.text('0.75 g'), findsOneWidget);
    expect(find.text('Valid samples'), findsOneWidget);
    await tester.scrollUntilVisible(
      find.textContaining('not physically validated'),
      300,
    );
    expect(find.textContaining('not physically validated'), findsOneWidget);
  });

  testWidgets(
    'lean estimate reports unavailable calibration without inventing an angle',
    (tester) async {
      messenger.setMockMethodCallHandler(channel, (call) async {
        expect(call.method, 'getLeanSummary');
        expect(call.arguments, {'tripId': 'trip-1'});
        return <String, Object?>{
          'reason': 'No stationary calibration was associated with this trip.',
        };
      });
      await tester.pumpWidget(
        const MaterialApp(home: TripLeanScreen(tripId: 'trip-1')),
      );
      await tester.pumpAndSettle();
      expect(
        find.text('No stationary calibration was associated with this trip.'),
        findsOneWidget,
      );
      expect(
        find.textContaining('not validated on a physical device'),
        findsOneWidget,
      );
      expect(find.text('0.0°'), findsNothing);
    },
  );

  testWidgets('lean estimate labels the capped score as heuristic', (
    tester,
  ) async {
    messenger.setMockMethodCallHandler(
      channel,
      (call) async => <String, Object?>{
        'reason': null,
        'accelerometerKey': 'accel',
        'gravityKey': 'gravity',
        'gyroscopeKey': 'gyro',
        'maxAbsoluteDegrees': 20.0,
        'peakQuality': 0.5,
        'validSamples': 70,
        'rejectedSamples': 2,
        'gaps': 1,
      },
    );
    await tester.pumpWidget(
      const MaterialApp(home: TripLeanScreen(tripId: 'trip-1')),
    );
    await tester.pumpAndSettle();
    expect(find.text('20.0°'), findsOneWidget);
    expect(find.text('50%'), findsOneWidget);
    expect(
      find.textContaining('not a probability or accuracy guarantee'),
      findsOneWidget,
    );
  });

  testWidgets(
    'offline GPS trace pages positions and excludes invalid coordinates',
    (tester) async {
      final calls = <Map<Object?, Object?>>[];
      messenger.setMockMethodCallHandler(channel, (call) async {
        expect(call.method, 'getTripGpsTrack');
        final args = call.arguments as Map<Object?, Object?>;
        calls.add(args);
        if (args.containsKey('afterId')) {
          return <String, Object>{
            'rows': [
              <String, Object?>{
                'elapsedNs': 2000,
                'offsetNs': 1000,
                'source': 1,
                'id': 4,
                'latitude': null,
                'longitude': null,
                'speedMps': null,
                'accuracy': null,
              },
            ],
            'hasMore': false,
          };
        }
        return <String, Object>{
          'rows': [
            <String, Object?>{
              'elapsedNs': 1000,
              'offsetNs': 0,
              'source': 1,
              'id': 1,
              'latitude': 1.0,
              'longitude': 179.9,
              'speedMps': null,
              'accuracy': 3.0,
            },
            <String, Object?>{
              'elapsedNs': 1000,
              'offsetNs': 0,
              'source': 1,
              'id': 2,
              'latitude': 1.1,
              'longitude': -179.9,
              'speedMps': null,
              'accuracy': 3.0,
            },
            <String, Object?>{
              'elapsedNs': 1000,
              'offsetNs': 0,
              'source': 1,
              'id': 3,
              'latitude': 100.0,
              'longitude': 1.0,
              'speedMps': null,
              'accuracy': 3.0,
            },
          ],
          'hasMore': true,
        };
      });
      await tester.pumpWidget(
        const MaterialApp(home: TripTrackScreen(tripId: 'trip-1')),
      );
      await tester.pumpAndSettle();
      expect(
        find.text('2 coordinates in range · 1 invalid coordinates'),
        findsOneWidget,
      );
      expect(find.textContaining('without map tiles'), findsOneWidget);
      await tester.tap(find.text('Next'));
      await tester.pumpAndSettle();
      expect(calls.last, {
        'tripId': 'trip-1',
        'afterElapsedNs': 1000,
        'afterSource': 1,
        'afterId': 3,
      });
      expect(find.text('No valid GPS positions on this page.'), findsOneWidget);
      await tester.tap(find.text('Previous'));
      await tester.pumpAndSettle();
      expect(calls.last, {'tripId': 'trip-1'});
    },
  );

  testWidgets('chart cursor selects nearby raw samples without bridging gaps', (
    tester,
  ) async {
    messenger.setMockMethodCallHandler(
      channel,
      (_) async => <String, Object>{
        'rows': [
          <String, Object?>{
            'elapsedNs': 1000000000,
            'offsetNs': 0,
            'source': 1,
            'id': 1,
            'latitude': 1.0,
            'longitude': 2.0,
            'speedMps': 5.0,
            'accuracy': 3.0,
          },
          <String, Object?>{
            'elapsedNs': 1500000000,
            'offsetNs': 500000000,
            'source': 0,
            'id': 1,
            'sensorKey': 'accel',
            'sensorType': 1,
            'x': 1.0,
            'y': 2.0,
            'z': 3.0,
            'accuracy': 3.0,
          },
          <String, Object?>{
            'elapsedNs': 5000000000,
            'offsetNs': 4000000000,
            'source': 1,
            'id': 2,
            'latitude': 3.0,
            'longitude': 4.0,
            'speedMps': 7.0,
            'accuracy': 3.0,
          },
          <String, Object?>{
            'elapsedNs': 6000000000,
            'offsetNs': 5000000000,
            'source': 0,
            'id': 2,
            'sensorKey': 'accel',
            'sensorType': 1,
            'x': 4.0,
            'y': 5.0,
            'z': 6.0,
            'accuracy': 3.0,
          },
        ],
        'hasMore': false,
      },
    );
    await tester.pumpWidget(
      const MaterialApp(home: TripTimelineScreen(tripId: 'trip-1')),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text('Synchronized charts'));
    await tester.pumpAndSettle();
    expect(
      find.textContaining('Nearest GPS at 0.000 s: latitude 1.000000'),
      findsOneWidget,
    );
    expect(
      find.textContaining('Nearest accelerometer at 0.500 s: x 1.000'),
      findsOneWidget,
    );
    tester.widget<Slider>(find.byType(Slider)).onChanged!(0.5);
    await tester.pump();
    expect(find.text('No GPS fix within 1 s on this page.'), findsOneWidget);
    expect(
      find.text('No selected accelerometer sample within 1 s on this page.'),
      findsOneWidget,
    );
    tester.widget<Slider>(find.byType(Slider)).onChanged!(1.0);
    await tester.pump();
    expect(
      find.textContaining('Nearest GPS at 4.000 s: latitude 3.000000'),
      findsOneWidget,
    );
    expect(
      find.textContaining('Nearest accelerometer at 5.000 s: x 4.000'),
      findsOneWidget,
    );
  });

  testWidgets('timeline paginates equal timestamps using the complete cursor', (
    tester,
  ) async {
    final calls = <Map<Object?, Object?>>[];
    messenger.setMockMethodCallHandler(channel, (call) async {
      expect(call.method, 'getTripTimeline');
      final args = call.arguments as Map<Object?, Object?>;
      calls.add(args);
      if (args.containsKey('afterId')) {
        return <String, Object>{
          'rows': [
            <String, Object?>{
              'elapsedNs': 2000,
              'offsetNs': 1000,
              'source': 0,
              'id': 3,
              'sensorKey': 'accel',
              'sensorType': 1,
              'x': 9.0,
              'y': 0.0,
              'z': 3.0,
              'accuracy': 0.0,
            },
            <String, Object?>{
              'elapsedNs': 2000,
              'offsetNs': 1000,
              'source': 1,
              'id': 5,
              'latitude': 48.856612,
              'longitude': 2.352221,
              'speedMps': null,
              'accuracy': 3.0,
            },
          ],
          'hasMore': false,
        };
      }
      return <String, Object>{
        'rows': [
          <String, Object?>{
            'elapsedNs': 2000,
            'offsetNs': 1000,
            'source': 0,
            'id': 4,
            'sensorKey': 'accel',
            'sensorType': 1,
            'x': 1.0,
            'y': null,
            'z': 3.0,
            'accuracy': 3.0,
          },
        ],
        'hasMore': true,
      };
    });
    await tester.pumpWidget(
      const MaterialApp(home: TripTimelineScreen(tripId: 'trip-1')),
    );
    await tester.pumpAndSettle();
    expect(find.textContaining('y unavailable'), findsOneWidget);
    await tester.tap(find.text('Synchronized charts'));
    await tester.pumpAndSettle();
    expect(
      find.text('Phone-frame acceleration X (m/s²) · 1 samples'),
      findsOneWidget,
    );
    expect(find.text('Range: 1.00 to 1.00'), findsOneWidget);
    expect(find.text('No samples in this page.'), findsOneWidget);
    await tester.tap(find.text('Synchronized charts'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Next'));
    await tester.pumpAndSettle();
    expect(calls.last, {
      'tripId': 'trip-1',
      'afterElapsedNs': 2000,
      'afterSource': 0,
      'afterId': 4,
    });
    expect(find.textContaining('48.856612'), findsOneWidget);
    expect(find.textContaining('Speed unavailable'), findsOneWidget);
    await tester.tap(find.text('Previous'));
    await tester.pumpAndSettle();
    expect(calls.last, {'tripId': 'trip-1'});
    expect(find.textContaining('y unavailable'), findsOneWidget);
  });

  test(
    'JSON and ZIP picker cancellation is not treated as an export',
    () async {
      messenger.setMockMethodCallHandler(
        channel,
        (_) async => {'cancelled': true},
      );
      final json = await TelemetryBridge().exportJson('trip-1');
      final archive = await TelemetryBridge().exportArchive('trip-1');
      expect(json.cancelled, isTrue);
      expect(json.writtenRows, isNull);
      expect(archive.cancelled, isTrue);
      expect(archive.writtenRows, isNull);
      expect(archive.writtenPoints, isNull);
      expect(archive.skippedPoints, isNull);
    },
  );
}
