// ignore: deprecated_member_use
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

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
  bool _exporting = false;

  @override
  void initState() {
    super.initState();
    _summary = _bridge.getGnssSummary(widget.trip.id);
  }

  void _refresh() {
    setState(() => _summary = _bridge.getGnssSummary(widget.trip.id));
  }

  Future<void> _exportGpx() async {
    setState(() => _exporting = true);
    try {
      final result = await _bridge.exportGpx(widget.trip.id);
      if (!mounted || result.cancelled) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            'GPX saved: ${result.writtenPoints} points; '
            '${result.skippedPoints} invalid points skipped.',
          ),
        ),
      );
    } on PlatformException catch (error) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(
              '${error.code}: ${error.message ?? 'GPX export failed'}',
            ),
          ),
        );
      }
    } on Object catch (error) {
      if (mounted) {
        ScaffoldMessenger.of(context)
            .showSnackBar(SnackBar(content: Text('GPX export failed: $error')));
      }
    } finally {
      if (mounted) setState(() => _exporting = false);
    }
  }

  Future<void> _exportCsv() async {
    setState(() => _exporting = true);
    try {
      final result = await _bridge.exportCsv(widget.trip.id);
      if (!mounted || result.cancelled) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('CSV saved: ${result.writtenRows} rows.')),
      );
    } on PlatformException catch (error) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(
              '${error.code}: ${error.message ?? 'CSV export failed'}',
            ),
          ),
        );
      }
    } on Object catch (error) {
      if (mounted) {
        ScaffoldMessenger.of(context)
            .showSnackBar(SnackBar(content: Text('CSV export failed: $error')));
      }
    } finally {
      if (mounted) setState(() => _exporting = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('GNSS summary'),
        actions: [
          IconButton(
            tooltip: 'Export GPX',
            onPressed: _exporting || widget.trip.state == 'recording'
                ? null
                : _exportGpx,
            icon: const Icon(Icons.file_download_outlined),
          ),
          IconButton(
            tooltip: 'Export CSV',
            onPressed: _exporting || widget.trip.state == 'recording'
                ? null
                : _exportCsv,
            icon: const Icon(Icons.table_view_outlined),
          ),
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
