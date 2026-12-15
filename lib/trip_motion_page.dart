// ignore: deprecated_member_use
import 'package:flutter/material.dart';

import 'telemetry_bridge.dart';
import 'trip_lean_page.dart';
import 'trip_timeline_page.dart';

class TripMotionScreen extends StatefulWidget {
  const TripMotionScreen({super.key, required this.tripId});

  final String tripId;

  @override
  State<TripMotionScreen> createState() => _TripMotionScreenState();
}

class _TripMotionScreenState extends State<TripMotionScreen> {
  final _bridge = TelemetryBridge();
  late Future<MotionTripSummary> _summary;

  @override
  void initState() {
    super.initState();
    _summary = _bridge.getMotionSummary(widget.tripId);
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(
      title: const Text('Motion analysis'),
      actions: [
        IconButton(
          tooltip: 'Experimental lean estimate',
          onPressed: () => Navigator.of(context).push(
            MaterialPageRoute<void>(
              builder: (_) => TripLeanScreen(tripId: widget.tripId),
            ),
          ),
          icon: const Icon(Icons.rotate_right),
        ),
        IconButton(
          tooltip: 'Synchronized timeline',
          onPressed: () => Navigator.of(context).push(
            MaterialPageRoute<void>(
              builder: (_) => TripTimelineScreen(tripId: widget.tripId),
            ),
          ),
          icon: const Icon(Icons.view_timeline_outlined),
        ),
        IconButton(
          tooltip: 'Refresh motion analysis',
          onPressed: () => setState(
            () => _summary = _bridge.getMotionSummary(widget.tripId),
          ),
          icon: const Icon(Icons.refresh),
        ),
      ],
    ),
    body: FutureBuilder<MotionTripSummary>(
      future: _summary,
      builder: (context, snapshot) {
        if (snapshot.hasError) {
          return Padding(
            padding: const EdgeInsets.all(16),
            child: Text('Could not load motion analysis: ${snapshot.error}'),
          );
        }
        final summary = snapshot.data;
        if (summary == null)
          return const Center(child: CircularProgressIndicator());
        final reason = summary.reason;
        if (reason != null) {
          return Padding(
            padding: const EdgeInsets.all(16),
            child: Text(reason),
          );
        }
        String g(double? value) =>
            value == null ? 'Not available' : '${value.toStringAsFixed(2)} g';
        return ListView(
          padding: const EdgeInsets.all(16),
          children: [
            _Metric(
              title: 'Maximum acceleration',
              value: g(summary.maxAccelerationG),
            ),
            _Metric(title: 'Maximum braking', value: g(summary.maxBrakingG)),
            _Metric(
              title: 'Maximum lateral acceleration',
              value: g(summary.maxLateralG),
            ),
            _Metric(
              title: 'Maximum vertical linear acceleration',
              value: g(summary.maxVerticalG),
            ),
            _Metric(
              title: 'Maximum total linear acceleration',
              value: g(summary.maxTotalG),
            ),
            _Metric(title: 'Valid samples', value: '${summary.validSamples}'),
            _Metric(
              title: 'Rejected samples',
              value: '${summary.rejectedSamples}',
            ),
            if ((summary.validSamples ?? 0) > 0) ...[
              _Metric(
                title: 'Acceleration events',
                value: '${summary.accelerationEvents}',
              ),
              _Metric(
                title: 'Braking events',
                value: '${summary.brakingEvents}',
              ),
            ],
            const SizedBox(height: 12),
            Text('Accelerometer: ${summary.accelerometerKey}'),
            Text('Gravity sensor: ${summary.gravityKey}'),
            Text(
              summary.hasCalibration
                  ? 'A calibration is associated with this trip.'
                  : 'No calibration is associated with this trip.',
            ),
            const SizedBox(height: 12),
            const Text(
              'Estimates use the saved mount orientation and nearby gravity samples. '
              'Calibration biases are not applied. Unreliable samples and gaps are excluded; '
              'peaks and event thresholds are provisional and not physically validated.',
            ),
          ],
        );
      },
    ),
  );
}

class _Metric extends StatelessWidget {
  const _Metric({required this.title, required this.value});

  final String title;
  final String value;

  @override
  Widget build(BuildContext context) => Card(
    child: ListTile(title: Text(title), trailing: Text(value)),
  );
}
