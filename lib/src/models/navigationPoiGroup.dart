import 'wayPoint.dart';

/// Points drawn on the full-screen turn-by-turn map (startFullScreenNavigation),
/// e.g. low bridges near the route. One icon per group, as for setPOI; no
/// labels — at driving zoom the icon carries the information.
class NavigationPoiGroup {
  final String groupName;

  /// Base64 PNG, as for setPOI.
  final String image;
  final double iconSize;
  final List<WayPoint> wayPoints;

  const NavigationPoiGroup({
    required this.groupName,
    required this.image,
    required this.iconSize,
    required this.wayPoints,
  });

  Map<String, Object?> toMap() => {
        'group': groupName,
        'icon': image,
        'iconSize': iconSize,
        'poi': [
          for (final w in wayPoints)
            if (w.latitude != null && w.longitude != null)
              {
                'Id': w.id,
                'Name': w.name,
                'Latitude': w.latitude,
                'Longitude': w.longitude,
              }
        ],
      };
}
