import 'dart:async';

// ignore: deprecated_member_use
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'telemetry_bridge.dart';

class TripTimelineScreen extends StatefulWidget {
  const TripTimelineScreen({super.key, required this.tripId});

  final String tripId;

  @override
  State<TripTimelineScreen> createState() => _TripTimelineScreenState();
}

class _TripTimelineScreenState extends State<TripTimelineScreen> {
  final _bridge = TelemetryBridge();
  final List<TimelineEntry?> _starts = [null];
  TripTimelinePage? _page;
  int _index = 0;
  bool _loading = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    unawaited(_load(0, null));
  }

  Future<void> _load(int index, TimelineEntry? after) async {
    if (_loading) return;
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final page = await _bridge.getTripTimeline(widget.tripId, after: after);
      if (!mounted) return;
      setState(() {
        if (index >= _starts.length) {
          _starts.add(after);
        } else {
          _starts[index] = after;
          _starts.removeRange(index + 1, _starts.length);
        }
        _page = page;
        _index = index;
      });
    } on PlatformException catch (error) {
      if (mounted)
        setState(
          () => _error = '${error.code}: ${error.message ?? 'Timeline failed'}',
        );
    } on Object catch (error) {
      if (mounted) setState(() => _error = error.toString());
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final page = _page;
    return Scaffold(
      appBar: AppBar(title: const Text('Synchronized timeline')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          const Text(
            'Raw GPS, accelerometer, gyroscope and gravity records share a monotonic timeline. '
            'Sensor vectors show their first three components; no values are interpolated.',
          ),
          if (_error != null)
            Text(
              _error!,
              style: TextStyle(color: Theme.of(context).colorScheme.error),
            ),
          if (_loading) const LinearProgressIndicator(),
          if (page != null) ...[
            Row(
              children: [
                TextButton(
                  onPressed: _loading || _index == 0
                      ? null
                      : () => unawaited(_load(_index - 1, _starts[_index - 1])),
                  child: const Text('Previous'),
                ),
                Expanded(child: Center(child: Text('Page ${_index + 1}'))),
                TextButton(
                  onPressed: _loading || !page.hasMore || page.rows.isEmpty
                      ? null
                      : () => unawaited(_load(_index + 1, page.rows.last)),
                  child: const Text('Next'),
                ),
              ],
            ),
            if (page.rows.isEmpty)
              const Text('No recorded GPS or IMU samples.'),
            if (page.rows.isNotEmpty)
              _TimelineCharts(key: ValueKey(_index), rows: page.rows),
            for (final entry in page.rows) _TimelineCard(entry: entry),
          ],
        ],
      ),
    );
  }
}

class _TimelineCharts extends StatefulWidget {
  const _TimelineCharts({super.key, required this.rows});
  final List<TimelineEntry> rows;

  @override
  State<_TimelineCharts> createState() => _TimelineChartsState();
}

class _TimelineChartsState extends State<_TimelineCharts> {
  late final List<String> _sensorKeys;
  String? _selectedSensor;

  @override
  void initState() {
    super.initState();
    _sensorKeys =
        widget.rows
            .where(
              (row) =>
                  row.source == 0 &&
                  row.sensorType == 1 &&
                  row.sensorKey != null,
            )
            .map((row) => row.sensorKey!)
            .toSet()
            .toList()
          ..sort();
    _selectedSensor = _sensorKeys.isEmpty ? null : _sensorKeys.first;
  }

  @override
  Widget build(BuildContext context) {
    final start = widget.rows.first.offsetNs;
    final end = widget.rows.last.offsetNs;
    final gps = <_PlotPoint>[];
    final acceleration = <_PlotPoint>[];
    for (final row in widget.rows) {
      final speed = row.speedMps;
      if (row.source == 1 && speed != null && speed.isFinite && speed >= 0) {
        gps.add(_PlotPoint(row.offsetNs, speed * 3.6));
      }
      final x = row.x;
      if (row.source == 0 &&
          row.sensorType == 1 &&
          row.sensorKey == _selectedSensor &&
          (row.accuracy ?? 0) > 0 &&
          x != null &&
          x.isFinite) {
        acceleration.add(_PlotPoint(row.offsetNs, x));
      }
    }
    return ExpansionTile(
      title: const Text('Synchronized charts'),
      childrenPadding: const EdgeInsets.all(12),
      children: [
        Text(
          'Page interval: ${(start / 1000000000).toStringAsFixed(3)}–${(end / 1000000000).toStringAsFixed(3)} s',
        ),
        const Text(
          'Points are measured samples; gaps are not connected. Axes use separate scales.',
        ),
        if (_sensorKeys.isNotEmpty)
          DropdownButtonFormField<String>(
            initialValue: _selectedSensor,
            isExpanded: true,
            decoration: const InputDecoration(labelText: 'Accelerometer'),
            items: [
              for (final key in _sensorKeys)
                DropdownMenuItem(
                  value: key,
                  child: Text(key, overflow: TextOverflow.ellipsis),
                ),
            ],
            onChanged: (value) => setState(() => _selectedSensor = value),
          ),
        _ScatterChart(
          title: 'GPS speed (km/h)',
          points: gps,
          startNs: start,
          endNs: end,
        ),
        _ScatterChart(
          title: 'Phone-frame acceleration X (m/s²)',
          points: acceleration,
          startNs: start,
          endNs: end,
        ),
        const Text(
          'Raw, uncalibrated values; unreliable accelerometer samples are excluded. GPS speeds are not quality-filtered.',
        ),
      ],
    );
  }
}

class _PlotPoint {
  const _PlotPoint(this.timeNs, this.value);
  final int timeNs;
  final double value;
}

class _ScatterChart extends StatelessWidget {
  const _ScatterChart({
    required this.title,
    required this.points,
    required this.startNs,
    required this.endNs,
  });
  final String title;
  final List<_PlotPoint> points;
  final int startNs;
  final int endNs;

  @override
  Widget build(BuildContext context) {
    if (points.isEmpty)
      return ListTile(
        title: Text(title),
        subtitle: const Text('No samples in this page.'),
      );
    final minimum = points
        .map((point) => point.value)
        .reduce((a, b) => a < b ? a : b);
    final maximum = points
        .map((point) => point.value)
        .reduce((a, b) => a > b ? a : b);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text('$title · ${points.length} samples'),
        Text(
          'Range: ${minimum.toStringAsFixed(2)} to ${maximum.toStringAsFixed(2)}',
        ),
        Semantics(
          label: '$title: ${points.length} measured samples',
          child: SizedBox(
            height: 110,
            width: double.infinity,
            child: CustomPaint(
              painter: _ScatterPainter(
                points: points,
                startNs: startNs,
                endNs: endNs,
                minimum: minimum,
                maximum: maximum,
                color: Theme.of(context).colorScheme.primary,
              ),
            ),
          ),
        ),
      ],
    );
  }
}

class _ScatterPainter extends CustomPainter {
  const _ScatterPainter({
    required this.points,
    required this.startNs,
    required this.endNs,
    required this.minimum,
    required this.maximum,
    required this.color,
  });
  final List<_PlotPoint> points;
  final int startNs;
  final int endNs;
  final double minimum;
  final double maximum;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    const inset = 5.0;
    final paint = Paint()..color = color;
    final timeRange = endNs - startNs;
    final valueRange = maximum - minimum;
    for (final point in points) {
      final x = timeRange == 0 ? 0.5 : (point.timeNs - startNs) / timeRange;
      final y = valueRange == 0 ? 0.5 : (point.value - minimum) / valueRange;
      canvas.drawCircle(
        Offset(
          inset + x * (size.width - 2 * inset),
          size.height - inset - y * (size.height - 2 * inset),
        ),
        3,
        paint,
      );
    }
  }

  @override
  bool shouldRepaint(covariant _ScatterPainter oldDelegate) => true;
}

class _TimelineCard extends StatelessWidget {
  const _TimelineCard({required this.entry});

  final TimelineEntry entry;

  @override
  Widget build(BuildContext context) {
    String number(double? value) =>
        value == null ? 'unavailable' : value.toStringAsFixed(3);
    String coordinate(double? value) =>
        value == null ? 'unavailable' : value.toStringAsFixed(6);
    final title = entry.source == 1
        ? 'GPS'
        : switch (entry.sensorType) {
            1 => 'Accelerometer (m/s²)',
            4 => 'Gyroscope (rad/s)',
            9 => 'Gravity (m/s²)',
            _ => 'Sensor',
          };
    final details = entry.source == 1
        ? 'Latitude ${coordinate(entry.latitude)}, longitude ${coordinate(entry.longitude)}\n'
              'Speed ${number(entry.speedMps)} m/s · horizontal accuracy ${number(entry.accuracy)} m'
        : 'x ${number(entry.x)}, y ${number(entry.y)}, z ${number(entry.z)}\n'
              'Accuracy status ${number(entry.accuracy)} · ${entry.sensorKey}';
    return Card(
      child: ListTile(
        title: Text(
          '${(entry.offsetNs / 1000000000).toStringAsFixed(3)} s · $title',
        ),
        subtitle: Text(details),
      ),
    );
  }
}
