// ignore: deprecated_member_use
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:roadtrack/trip_history_page.dart';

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
      expect(call.method, 'getGnssSummary');
      expect(call.arguments, {'tripId': 'trip-1'});
      return <String, Object?>{
        'distanceM': null,
        'coveredDurationMs': 0,
        'maxProviderSpeedMps': null,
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
    expect(find.text('Not available'), findsNWidgets(2));
    expect(find.text('0.00 km'), findsNothing);
  });
}
