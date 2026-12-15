// ignore: deprecated_member_use
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'telemetry_bridge.dart';
import 'trip_motion_page.dart';
import 'trip_track_page.dart';

enum _ExportFormat { gpx, csv, json, zip }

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

  Future<void> _export(_ExportFormat format) async {
    setState(() => _exporting = true);
    try {
      final String message;
      switch (format) {
        case _ExportFormat.gpx:
          final result = await _bridge.exportGpx(widget.trip.id);
          if (result.cancelled) return;
          message =
              'GPX saved: ${result.writtenPoints} points; '
              '${result.skippedPoints} invalid points skipped.';
        case _ExportFormat.csv:
        case _ExportFormat.json:
          final result = format == _ExportFormat.csv
              ? await _bridge.exportCsv(widget.trip.id)
              : await _bridge.exportJson(widget.trip.id);
          if (result.cancelled) return;
          message =
              '${format.name.toUpperCase()} saved: ${result.writtenRows} rows.';
        case _ExportFormat.zip:
          final result = await _bridge.exportArchive(widget.trip.id);
          if (result.cancelled) return;
          message =
              'ZIP saved: ${result.writtenRows} rows, '
              '${result.writtenPoints} points; '
              '${result.skippedPoints} invalid points skipped.';
      }
      if (!mounted) return;
      ScaffoldMessenger.of(context)
          .showSnackBar(SnackBar(content: Text(message)));
    } on PlatformException catch (error) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(
              '${error.code}: ${error.message ?? '${format.name.toUpperCase()} export failed'}',
            ),
          ),
        );
      }
    } on Object catch (error) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text('${format.name.toUpperCase()} export failed: $error'),
          ),
        );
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
            tooltip: 'Offline GPS trace',
            onPressed: widget.trip.state == 'recording'
                ? null
                : () => Navigator.of(context).push(
                    MaterialPageRoute<void>(
                      builder: (_) => TripTrackScreen(tripId: widget.trip.id),
                    ),
                  ),
            icon: const Icon(Icons.route),
          ),
          IconButton(
            tooltip: 'Motion analysis',
            onPressed: widget.trip.state == 'recording'
                ? null
                : () => Navigator.of(context).push(
                    MaterialPageRoute<void>(
                      builder: (_) => TripMotionScreen(tripId: widget.trip.id),
                    ),
                  ),
            icon: const Icon(Icons.show_chart),
          ),
          PopupMenuButton<_ExportFormat>(
            tooltip: 'Export',
            enabled: !_exporting && widget.trip.state != 'recording',
            icon: const Icon(Icons.file_download_outlined),
            onSelected: _export,
            itemBuilder: (context) => [
              for (final format in _ExportFormat.values)
                PopupMenuItem(
                  value: format,
                  child: Text('Export ${format.name.toUpperCase()}'),
                ),
            ],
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
                title: 'Mean speed over valid GPS intervals',
                value: summary.meanCoveredSpeedMps == null
                    ? 'Not available'
                    : '${(summary.meanCoveredSpeedMps! * 3.6).toStringAsFixed(1)} km/h',
              ),
              _Metric(
                title: 'Estimated stopped time',
                value: summary.stoppedDurationMs == null
                    ? 'Not available'
                    : '${(summary.stoppedDurationMs! / 1000).toStringAsFixed(0)} s',
              ),
              _Metric(
                title: 'Time with classifiable speed',
                value:
                    '${(summary.speedCoveredDurationMs / 1000).toStringAsFixed(0)} s',
              ),
              _Metric(
                title: 'Estimated GPS ascent',
                value: summary.ascentM == null
                    ? 'Not available'
                    : '${summary.ascentM!.toStringAsFixed(0)} m',
              ),
              _Metric(
                title: 'Estimated GPS descent',
                value: summary.descentM == null
                    ? 'Not available'
                    : '${summary.descentM!.toStringAsFixed(0)} m',
              ),
              _Metric(
                title: 'Time with usable GPS altitude',
                value:
                    '${(summary.altitudeCoveredDurationMs / 1000).toStringAsFixed(0)} s',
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
                'Mean speed uses estimated distance and only valid intervals, not the full trip. '
                'Stopped time counts only intervals whose endpoint speeds plus reported uncertainties '
                'are at most 0.5 m/s; missing, uncertain and transition intervals are excluded. '
                'Ascent and descent use uncertain GPS altitude and may miss smaller changes. '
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
