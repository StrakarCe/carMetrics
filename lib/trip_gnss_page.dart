// ignore: deprecated_member_use
import 'package:flutter/material.dart';

import 'telemetry_bridge.dart';

class TripGnssScreen extends StatefulWidget {
  const TripGnssScreen({super.key, required this.trip});

  final TripHistoryEntry trip;

  @override
  State<TripGnssScreen> createState() => _TripGnssScreenState();
}

class _TripGnssScreenState extends State<TripGnssScreen> {
  final _bridge = TelemetryBridge();
  late Future<GnssTripSummary> _summary;

  @override
  void initState() {
    super.initState();
    _summary = _bridge.getGnssSummary(widget.trip.id);
  }

  void _refresh() {
    setState(() => _summary = _bridge.getGnssSummary(widget.trip.id));
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('GNSS summary'),
        actions: [
          IconButton(
            tooltip: 'Refresh GNSS summary',
            onPressed: _refresh,
            icon: const Icon(Icons.refresh),
          ),
        ],
      ),
      body: FutureBuilder<GnssTripSummary>(
        future: _summary,
        builder: (context, snapshot) {
          if (snapshot.hasError) {
            return Padding(
              padding: const EdgeInsets.all(16),
              child: Text('Could not load GNSS summary: ${snapshot.error}'),
            );
          }
          final summary = snapshot.data;
          if (summary == null) {
            return const Center(child: CircularProgressIndicator());
          }
          final distance = summary.distanceM;
          final speed = summary.maxProviderSpeedMps;
          return ListView(
            padding: const EdgeInsets.all(16),
            children: [
              _Metric(
                title: 'Estimated distance',
                value: distance == null
                    ? 'Not available'
                    : '${(distance / 1000).toStringAsFixed(2)} km',
              ),
              _Metric(
                title: 'Maximum provider speed',
                value: speed == null
                    ? 'Not available'
                    : '${(speed * 3.6).toStringAsFixed(1)} km/h',
              ),
              _Metric(
                title: 'Time covered by valid GPS intervals',
                value:
                    '${(summary.coveredDurationMs / 1000).toStringAsFixed(0)} s',
              ),
              _Metric(title: 'Valid fixes', value: '${summary.validFixes}'),
              _Metric(
                title: 'Rejected fixes',
                value: '${summary.rejectedFixes}',
              ),
              _Metric(title: 'Data gaps', value: '${summary.gaps}'),
              const SizedBox(height: 12),
              const Text(
                'Distance is an estimate based on available GPS fixes. '
                'Uncertainty, rejected fixes and gaps can affect it. '
                'Speed is reported by the GPS provider and is not certified.',
              ),
            ],
          );
        },
      ),
    );
  }
}

class _Metric extends StatelessWidget {
  const _Metric({required this.title, required this.value});

  final String title;
  final String value;

  @override
  Widget build(BuildContext context) {
    return Card(
      child: ListTile(title: Text(title), trailing: Text(value)),
    );
  }
}
