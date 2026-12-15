import 'dart:async';

// ignore: deprecated_member_use
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'telemetry_bridge.dart';
import 'trip_gnss_page.dart';

class TripHistoryScreen extends StatefulWidget {
  const TripHistoryScreen({super.key});

  @override
  State<TripHistoryScreen> createState() => _TripHistoryScreenState();
}

class _TripHistoryScreenState extends State<TripHistoryScreen> {
  final _bridge = TelemetryBridge();
  final _searchController = TextEditingController();
  String _search = '';
  List<TripHistoryEntry> _trips = const [];
  bool _hasMore = false;
  bool _loading = false;
  bool _loaded = false;
  bool _deleting = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    unawaited(_load(refresh: true));
  }

  @override
  void dispose() {
    _searchController.dispose();
    super.dispose();
  }

  void _applySearch() {
    if (_loading || _deleting) return;
    setState(() {
      _search = _searchController.text.trim();
      _trips = const [];
      _hasMore = false;
      _loaded = false;
    });
    unawaited(_load(refresh: true));
  }

  Future<void> _load({bool refresh = false}) async {
    if (_loading || _deleting) return;
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final page = await _bridge.getTripHistory(
        before: refresh || _trips.isEmpty ? null : _trips.last,
        search: _search,
      );
      if (!mounted) return;
      setState(() {
        _trips = refresh ? page.trips : [..._trips, ...page.trips];
        _hasMore = page.hasMore;
        _loaded = true;
      });
    } on PlatformException catch (error) {
      if (mounted) {
        setState(
          () => _error = '${error.code}: ${error.message ?? 'History failed'}',
        );
      }
    } on Object catch (error) {
      if (mounted) setState(() => _error = error.toString());
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _delete(TripHistoryEntry trip) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: const Text('Delete trip permanently?'),
        content: const Text(
          'This permanently deletes the trip and its recorded GPS and sensor data. '
          'Exports already saved elsewhere are not deleted. This cannot be undone.',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialogContext).pop(false),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.of(dialogContext).pop(true),
            child: const Text('Delete trip'),
          ),
        ],
      ),
    );
    if (!mounted || confirmed != true || _loading || _deleting) return;
    setState(() {
      _deleting = true;
      _error = null;
    });
    try {
      await _bridge.deleteTrip(trip.id);
      if (mounted)
        setState(
          () => _trips = _trips.where((row) => row.id != trip.id).toList(),
        );
    } on PlatformException catch (error) {
      if (mounted)
        setState(
          () => _error = '${error.code}: ${error.message ?? 'Deletion failed'}',
        );
    } on Object catch (error) {
      if (mounted) setState(() => _error = error.toString());
    } finally {
      if (mounted) setState(() => _deleting = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('Trip history'),
        actions: [
          IconButton(
            tooltip: 'Refresh history',
            onPressed: _loading || _deleting
                ? null
                : () => _load(refresh: true),
            icon: const Icon(Icons.refresh),
          ),
        ],
      ),
      body: RefreshIndicator(
        onRefresh: () => _load(refresh: true),
        child: ListView(
          physics: const AlwaysScrollableScrollPhysics(),
          padding: const EdgeInsets.all(16),
          children: [
            TextField(
              controller: _searchController,
              maxLength: 128,
              textInputAction: TextInputAction.search,
              onSubmitted: (_) => _applySearch(),
              decoration: InputDecoration(
                labelText: 'Search vehicle name or trip ID',
                suffixIcon: IconButton(
                  tooltip: 'Search trips',
                  onPressed: _loading || _deleting ? null : _applySearch,
                  icon: const Icon(Icons.search),
                ),
              ),
            ),
            if (_error != null)
              Card(
                color: Theme.of(context).colorScheme.errorContainer,
                child: Padding(
                  padding: const EdgeInsets.all(16),
                  child: Text(_error!),
                ),
              ),
            if (_loaded && _trips.isEmpty && !_loading && !_hasMore)
              Card(
                child: ListTile(
                  title: Text(
                    _search.isEmpty ? 'No recorded trips' : 'No matching trips',
                  ),
                ),
              ),
            for (final trip in _trips)
              _TripCard(
                trip: trip,
                onDelete: _loading || _deleting || trip.state == 'recording'
                    ? null
                    : () => unawaited(_delete(trip)),
              ),
            if (_loading || _deleting)
              const Padding(
                padding: EdgeInsets.all(16),
                child: Center(child: CircularProgressIndicator()),
              )
            else if (_hasMore)
              OutlinedButton(onPressed: _load, child: const Text('Load more')),
          ],
        ),
      ),
    );
  }
}

class _TripCard extends StatelessWidget {
  const _TripCard({required this.trip, required this.onDelete});

  final TripHistoryEntry trip;
  final VoidCallback? onDelete;

  @override
  Widget build(BuildContext context) {
    final started = DateTime.fromMillisecondsSinceEpoch(trip.startedUtcMs)
        .toLocal()
        .toString()
        .substring(0, 16);
    final duration = trip.durationMs == null
        ? 'Not available'
        : _formatDuration(Duration(milliseconds: trip.durationMs!));
    return Card(
      child: ListTile(
        onTap: () {
          unawaited(
            Navigator.of(context).push(
              MaterialPageRoute<void>(
                builder: (_) => TripGnssScreen(trip: trip),
              ),
            ),
          );
        },
        title: Text('$started · ${trip.state}'),
        subtitle: Text(
          'Duration: $duration\n'
          '${trip.vehicleName == null ? '' : 'Vehicle: ${trip.vehicleName} (${trip.vehicleKind})\n'}'
          'Samples received: ${trip.acceptedSamples} · saved: ${trip.savedSamples} · '
          'dropped: ${trip.droppedSamples}'
          '${trip.error == null ? '' : '\nError: ${trip.error}'}',
        ),
        isThreeLine: true,
        trailing: IconButton(
          tooltip: 'Delete trip',
          onPressed: onDelete,
          icon: const Icon(Icons.delete_outline),
        ),
      ),
    );
  }

  String _formatDuration(Duration duration) {
    final hours = duration.inHours;
    final minutes = (duration.inMinutes % 60).toString().padLeft(2, '0');
    final seconds = (duration.inSeconds % 60).toString().padLeft(2, '0');
    return '$hours:$minutes:$seconds';
  }
}
