// ignore: deprecated_member_use
import 'package:flutter/material.dart';

import 'telemetry_bridge.dart';

class TripLeanScreen extends StatefulWidget {
  const TripLeanScreen({super.key, required this.tripId});

  final String tripId;

  @override
  State<TripLeanScreen> createState() => _TripLeanScreenState();
}

class _TripLeanScreenState extends State<TripLeanScreen> {
  final _bridge = TelemetryBridge();
  late Future<LeanTripSummary> _summary;

  @override
  void initState() {
    super.initState();
    _summary = _bridge.getLeanSummary(widget.tripId);
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(
      title: const Text('Experimental lean estimate'),
      actions: [
        IconButton(
          tooltip: 'Refresh lean estimate',
          onPressed: () =>
              setState(() => _summary = _bridge.getLeanSummary(widget.tripId)),
          icon: const Icon(Icons.refresh),
        ),
      ],
    ),
    body: ListView(
      padding: const EdgeInsets.all(16),
      children: [
        const Text(
          'Experimental estimate, not validated on a physical device. Do not use for riding or safety decisions. '
          'Sustained acceleration in a turn can be mistaken for gravity.',
        ),
        const SizedBox(height: 16),
        FutureBuilder<LeanTripSummary>(
          future: _summary,
          builder: (context, snapshot) {
            if (snapshot.hasError)
              return Text('Could not load lean estimate: ${snapshot.error}');
            final summary = snapshot.data;
            if (summary == null)
              return const Center(child: CircularProgressIndicator());
            if (summary.reason != null) return Text(summary.reason!);
            final degrees = summary.maxAbsoluteDegrees;
            final quality = summary.peakQuality;
            return Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                ListTile(
                  title: const Text('Maximum absolute estimated roll'),
                  trailing: Text(
                    degrees == null
                        ? 'Not available'
                        : '${degrees.toStringAsFixed(1)}°',
                  ),
                ),
                ListTile(
                  title: const Text('Heuristic stability at peak'),
                  trailing: Text(
                    quality == null
                        ? 'Not available'
                        : '${(quality * 100).toStringAsFixed(0)}%',
                  ),
                ),
                if (degrees == null)
                  const Text(
                    'Not enough continuous, stable calibrated sensor data.',
                  ),
                Text(
                  'Accepted gyro samples: ${summary.validSamples} · rejected: ${summary.rejectedSamples} · gaps: ${summary.gaps}',
                ),
                const SizedBox(height: 12),
                const Text(
                  'The stability score is a provisional heuristic, not a probability or accuracy guarantee, '
                  'and is capped at 50%. Calibration bias is used only with the same identified sensors.',
                ),
                const SizedBox(height: 12),
                Text('Accelerometer: ${summary.accelerometerKey}'),
                Text('Gravity sensor: ${summary.gravityKey}'),
                Text('Gyroscope: ${summary.gyroscopeKey}'),
              ],
            );
          },
        ),
      ],
    ),
  );
}
