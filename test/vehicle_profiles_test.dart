// ignore: deprecated_member_use
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:roadtrack/main.dart';
import 'package:roadtrack/mount_profiles_page.dart';
import 'package:roadtrack/telemetry_bridge.dart';
import 'package:roadtrack/vehicle_profiles_page.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('roadtrack/control/v1');
  const events = MethodChannel('roadtrack/events/v1');
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;

  tearDown(() {
    messenger.setMockMethodCallHandler(channel, null);
    messenger.setMockMethodCallHandler(events, null);
  });

  testWidgets('shows only the current native GPS speed while recording', (
    tester,
  ) async {
    var speedAvailable = true;
    messenger.setMockMethodCallHandler(events, (_) async => null);
    messenger.setMockMethodCallHandler(channel, (call) async {
      switch (call.method) {
        case 'getCapabilities':
        case 'listVehicles':
          return <Object>[];
        case 'getRecordingState':
          return <String, Object?>{
            'tripId': 't1',
            'state': 'recording',
            'gpsState': 'receiving',
            'acceptedSamples': 1,
            'savedSamples': 1,
            'droppedSamples': 0,
            'ratesHz': <String, double>{},
            'sensorStates': <String, String>{},
            'liveSpeedMps': speedAvailable ? 12.0 : null,
            'liveDurationMs': speedAvailable ? 3723000 : null,
            'batteryPercent': speedAvailable ? 62 : null,
            'storageAvailableBytes': speedAvailable ? 104857600 : null,
            'storageLow': speedAvailable,
            'storageError': speedAvailable
                ? null
                : 'Storage status unavailable: filesystem error',
            'error': null,
          };
        default:
          throw PlatformException(code: 'unexpected_method');
      }
    });
    await tester.pumpWidget(const MaterialApp(home: RecordingPage()));
    await tester.pumpAndSettle();
    expect(find.text('GPS speed: 43.2 km/h'), findsOneWidget);
    expect(find.text('Duration: 1:02:03'), findsOneWidget);
    expect(find.text('Battery: 62%'), findsOneWidget);
    expect(find.text('Storage available: 100 MiB'), findsOneWidget);
    expect(find.textContaining('Low storage:'), findsOneWidget);
    speedAvailable = false;
    await tester.tap(find.byTooltip('Refresh diagnostics'));
    await tester.pumpAndSettle();
    expect(find.text('GPS speed: Not available'), findsOneWidget);
    expect(find.text('Duration: Not available'), findsOneWidget);
    expect(find.text('Battery: Not available'), findsOneWidget);
    expect(
      find.text('Storage status unavailable: filesystem error'),
      findsOneWidget,
    );
    expect(find.textContaining('Low storage:'), findsNothing);
    expect(find.text('GPS speed: 0.0 km/h'), findsNothing);
  });

  testWidgets('creates, edits and deletes a vehicle profile', (tester) async {
    final vehicles = <Map<String, Object>>[];
    messenger.setMockMethodCallHandler(channel, (call) async {
      switch (call.method) {
        case 'listVehicles':
          return vehicles;
        case 'saveVehicle':
          final args = call.arguments as Map<Object?, Object?>;
          final profile = <String, Object>{
            'id': args['id'] as String? ?? 'v1',
            'name': args['name']! as String,
            'kind': args['kind']! as String,
            'createdUtcMs': 100,
          };
          vehicles
            ..clear()
            ..add(profile);
          return profile['id'];
        case 'deleteVehicle':
          expect((call.arguments as Map<Object?, Object?>)['id'], 'v1');
          vehicles.clear();
          return null;
        default:
          throw PlatformException(code: 'unexpected_method');
      }
    });

    await tester.pumpWidget(const MaterialApp(home: VehicleProfilesScreen()));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Add vehicle'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(find.text('Enter a vehicle name'), findsOneWidget);
    await tester.enterText(find.byType(TextFormField), 'Roadster');
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(find.text('Roadster'), findsOneWidget);

    await tester.tap(find.byTooltip('Edit Roadster'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextFormField), 'Tourer');
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(find.text('Tourer'), findsOneWidget);

    await tester.tap(find.byTooltip('Delete Tourer'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Delete'));
    await tester.pumpAndSettle();
    expect(find.text('Tourer'), findsNothing);
  });

  testWidgets('displays deletion errors without removing the profile', (
    tester,
  ) async {
    messenger.setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'listVehicles') {
        return [
          <String, Object>{
            'id': 'v1',
            'name': 'Bike',
            'kind': 'motorcycle',
            'createdUtcMs': 100,
          },
        ];
      }
      throw PlatformException(
        code: 'vehicle_in_use',
        message: 'A recording is using this vehicle.',
      );
    });

    await tester.pumpWidget(const MaterialApp(home: VehicleProfilesScreen()));
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('Delete Bike'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Delete'));
    await tester.pumpAndSettle();
    expect(find.textContaining('vehicle_in_use'), findsOneWidget);
    expect(find.text('Bike'), findsOneWidget);
  });

  test('sends the selected vehicle when starting a trip', () async {
    messenger.setMockMethodCallHandler(channel, (call) async {
      expect(call.method, 'startTrip');
      expect(call.arguments, {'vehicleId': 'v1'});
      return 'trip-1';
    });

    expect(await TelemetryBridge().startTrip(vehicleId: 'v1'), 'trip-1');
  });

  testWidgets(
    'orientation presets map phone axes to the described directions',
    (tester) async {
      messenger.setMockMethodCallHandler(channel, (_) async => <Object>[]);
      await tester.pumpWidget(
        const MaterialApp(home: MountProfilesScreen(vehicleId: 'v1')),
      );
      await tester.pumpAndSettle();
      await tester.tap(find.text('Add mount'));
      await tester.pumpAndSettle();

      List<double> rotate(List<double> q, List<double> v) {
        final w = q[0], x = q[1], y = q[2], z = q[3];
        final tx = 2 * (y * v[2] - z * v[1]);
        final ty = 2 * (z * v[0] - x * v[2]);
        final tz = 2 * (x * v[1] - y * v[0]);
        return [
          v[0] + w * tx + y * tz - z * ty,
          v[1] + w * ty + z * tx - x * tz,
          v[2] + w * tz + x * ty - y * tx,
        ];
      }

      final cases = <String, (List<double>, List<double>)>{
        'Screen up, top forward': ([1, 0, 0], [0, 0, 1]),
        'Screen up, top backward': ([-1, 0, 0], [0, 0, 1]),
        'Screen up, top left': ([0, 1, 0], [0, 0, 1]),
        'Screen up, top right': ([0, -1, 0], [0, 0, 1]),
        'Screen rearward, top up': ([0, 0, 1], [-1, 0, 0]),
      };
      for (final entry in cases.entries) {
        await tester.tap(find.byTooltip('Choose orientation preset'));
        await tester.pumpAndSettle();
        await tester.tap(find.text(entry.key));
        await tester.pumpAndSettle();
        final fields = tester
            .widgetList<TextFormField>(find.byType(TextFormField))
            .toList();
        final q = fields
            .skip(1)
            .map((field) => double.parse(field.controller!.text))
            .toList();
        final top = rotate(q, [0, 1, 0]);
        final screen = rotate(q, [0, 0, 1]);
        for (var index = 0; index < 3; index++) {
          expect(top[index], closeTo(entry.value.$1[index], 1e-12));
          expect(screen[index], closeTo(entry.value.$2[index], 1e-12));
        }
      }
    },
  );

  testWidgets('creates and deletes a mount profile', (tester) async {
    final mounts = <Map<String, Object>>[];
    messenger.setMockMethodCallHandler(channel, (call) async {
      switch (call.method) {
        case 'listMounts':
          expect(call.arguments, {'vehicleId': 'v1'});
          return mounts;
        case 'saveMount':
          final args = call.arguments as Map<Object?, Object?>;
          expect(args['quaternion'], [1.0, 0.0, 0.0, 0.0]);
          mounts.add({
            'id': 'm1',
            'vehicleId': 'v1',
            'name': args['name']! as String,
            'quaternion': args['quaternion']! as List<Object?>,
            'createdUtcMs': 100,
          });
          return 'm1';
        case 'deleteMount':
          expect(call.arguments, {'id': 'm1'});
          mounts.clear();
          return null;
        default:
          throw PlatformException(code: 'unexpected_method');
      }
    });
    await tester.pumpWidget(
      const MaterialApp(home: MountProfilesScreen(vehicleId: 'v1')),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text('Add mount'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(find.text('Enter a mount name'), findsOneWidget);
    final fields = find.byType(TextFormField);
    await tester.enterText(fields.at(0), 'Dashboard');
    await tester.enterText(fields.at(1), '1');
    await tester.enterText(fields.at(2), '0');
    await tester.enterText(fields.at(3), '0');
    await tester.enterText(fields.at(4), '0');
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(find.text('Dashboard'), findsOneWidget);
    await tester.tap(find.byTooltip('Delete Dashboard'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Delete'));
    await tester.pumpAndSettle();
    expect(find.text('Dashboard'), findsNothing);
  });

  testWidgets('confirms stationary calibration and reports rejection', (
    tester,
  ) async {
    var calibrated = false;
    messenger.setMockMethodCallHandler(channel, (call) async {
      switch (call.method) {
        case 'listMounts':
          return [
            <String, Object>{
              'id': 'm1',
              'vehicleId': 'v1',
              'name': 'Dashboard',
              'quaternion': [1.0, 0.0, 0.0, 0.0],
              'createdUtcMs': 100,
            },
          ];
        case 'calibrateMount':
          expect(call.arguments, {'id': 'm1'});
          calibrated = true;
          return <String, Object?>{
            'accepted': false,
            'reason': 'Acceleration is not stable enough.',
            'sampleCount': 120,
            'quality': 0.0,
            'accelerationDeviation': 1.0,
            'gyroscopeDeviation': 0.01,
          };
        default:
          throw PlatformException(code: 'unexpected_method');
      }
    });
    await tester.pumpWidget(
      const MaterialApp(home: MountProfilesScreen(vehicleId: 'v1')),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('Calibrate Dashboard'));
    await tester.pumpAndSettle();
    expect(calibrated, isFalse);
    expect(find.textContaining('Park safely'), findsOneWidget);
    await tester.tap(find.text('Start calibration'));
    await tester.pumpAndSettle();
    expect(calibrated, isTrue);
    expect(find.text('Calibration rejected'), findsOneWidget);
    expect(
      find.textContaining('Acceleration is not stable enough'),
      findsOneWidget,
    );
  });

  testWidgets('shows an accepted calibration after it is saved', (
    tester,
  ) async {
    var saved = false;
    messenger.setMockMethodCallHandler(channel, (call) async {
      switch (call.method) {
        case 'listMounts':
          return [
            <String, Object?>{
              'id': 'm1',
              'vehicleId': 'v1',
              'name': 'Dashboard',
              'quaternion': [1.0, 0.0, 0.0, 0.0],
              'createdUtcMs': 100,
              'calibrationQuality': saved ? 0.8 : null,
              'calibrationSampleCount': saved ? 120 : null,
              'calibrationCreatedUtcMs': saved ? 200 : null,
            },
          ];
        case 'calibrateMount':
          saved = true;
          return <String, Object?>{
            'accepted': true,
            'sampleCount': 120,
            'quality': 0.8,
            'accelerationDeviation': 0.05,
            'gyroscopeDeviation': 0.002,
          };
        default:
          throw PlatformException(code: 'unexpected_method');
      }
    });
    await tester.pumpWidget(
      const MaterialApp(home: MountProfilesScreen(vehicleId: 'v1')),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('Calibrate Dashboard'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Start calibration'));
    await tester.pumpAndSettle();
    expect(find.text('Calibration saved'), findsOneWidget);
    await tester.tap(find.text('OK'));
    await tester.pumpAndSettle();
    expect(find.textContaining('Calibrated: 80% stability'), findsOneWidget);
  });

  testWidgets('records a trip with the selected vehicle and mount', (
    tester,
  ) async {
    var started = false;
    messenger.setMockMethodCallHandler(events, (_) async => null);
    messenger.setMockMethodCallHandler(channel, (call) async {
      switch (call.method) {
        case 'getCapabilities':
          return <Object>[];
        case 'getRecordingState':
          return <String, Object?>{
            'tripId': started ? 'trip-1' : null,
            'state': started ? 'recording' : 'idle',
            'gpsState': 'waiting',
            'acceptedSamples': 0,
            'savedSamples': 0,
            'droppedSamples': 0,
            'ratesHz': <String, double>{},
            'sensorStates': <String, String>{},
            'error': null,
          };
        case 'listVehicles':
          return [
            <String, Object>{
              'id': 'v1',
              'name': 'Bike',
              'kind': 'motorcycle',
              'createdUtcMs': 100,
            },
          ];
        case 'requestPermissions':
          return true;
        case 'listMounts':
          return [
            <String, Object>{
              'id': 'm1',
              'vehicleId': 'v1',
              'name': 'Dashboard',
              'quaternion': [1.0, 0.0, 0.0, 0.0],
              'createdUtcMs': 100,
            },
          ];
        case 'startTrip':
          expect(call.arguments, {'vehicleId': 'v1', 'mountId': 'm1'});
          started = true;
          return 'trip-1';
        default:
          throw PlatformException(code: 'unexpected_method');
      }
    });

    await tester.pumpWidget(const MaterialApp(home: RecordingPage()));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Start trip'));
    await tester.pumpAndSettle();
    expect(find.textContaining('No vehicle is selected.'), findsOneWidget);
    expect(
      find.textContaining('No mount orientation is selected.'),
      findsOneWidget,
    );
    await tester.tap(find.text('Return to setup'));
    await tester.pumpAndSettle();
    expect(started, isFalse);
    await tester.tap(find.text('Choose'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Bike'));
    await tester.pumpAndSettle();
    expect(find.text('Bike'), findsOneWidget);
    await tester.tap(find.text('Choose mount'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Dashboard'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Start trip'));
    await tester.pumpAndSettle();
    expect(find.text('Trip setup incomplete'), findsOneWidget);
    expect(
      find.textContaining('no current stationary calibration'),
      findsOneWidget,
    );
    await tester.tap(find.text('Return to setup'));
    await tester.pumpAndSettle();
    expect(started, isFalse);
    await tester.tap(find.text('Start trip'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Record anyway'));
    await tester.pumpAndSettle();
    expect(started, isTrue);
    expect(find.text('Stop recording'), findsOneWidget);
  });
}
