// ignore: deprecated_member_use
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:roadtrack/main.dart';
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

  testWidgets('records a trip with the vehicle selected in the interface', (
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
        case 'startTrip':
          expect(call.arguments, {'vehicleId': 'v1'});
          started = true;
          return 'trip-1';
        default:
          throw PlatformException(code: 'unexpected_method');
      }
    });

    await tester.pumpWidget(const MaterialApp(home: RecordingPage()));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Choose'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Bike'));
    await tester.pumpAndSettle();
    expect(find.text('Bike'), findsOneWidget);
    await tester.tap(find.text('Start trip'));
    await tester.pumpAndSettle();
    expect(started, isTrue);
    expect(find.text('Stop recording'), findsOneWidget);
  });
}
