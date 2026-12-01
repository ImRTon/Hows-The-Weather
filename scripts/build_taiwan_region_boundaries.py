"""Build the app's offline region map from the NLSC township shapefile ZIP.

Source: https://data.gov.tw/dataset/7441 (Open Government Data License v1.0).
Requires PyShp and Shapely. Run from the repository root with the ZIP path.
"""

import argparse
import io
import math
from pathlib import Path
import struct
import zipfile

import shapefile
from shapely import make_valid
from shapely.geometry import Polygon, box, shape
from shapely.ops import polylabel, transform, unary_union


RAW_DIR = Path('app/src/main/res/raw')
LONGITUDE_SCALE = math.cos(math.radians(24))
TAIWAN_AREA = box(118, 21.5, 123, 27)


def read_townships(zip_path):
    with zipfile.ZipFile(zip_path) as archive:
        stem, = [name[:-4] for name in archive.namelist()
                 if name.upper().endswith('.SHP') and Path(name).stem.upper().startswith('TOWN_MOI_')]
        with shapefile.Reader(
            shp=io.BytesIO(archive.read(stem + '.shp')),
            dbf=io.BytesIO(archive.read(stem + '.dbf')),
        ) as towns:
            return {
                (town.record.COUNTYNAME, town.record.TOWNNAME): make_valid(shape(town.shape.__geo_interface__))
                for town in towns.iterShapeRecords()
            }


def polygons(geometry):
    if isinstance(geometry, Polygon):
        if not geometry.is_empty:
            yield geometry
    elif hasattr(geometry, 'geoms'):
        for part in geometry.geoms:
            yield from polygons(part)


def write_name(output, name):
    encoded = name.encode('utf-8')
    output.write(struct.pack('>H', len(encoded)))
    output.write(encoded)


def write_boundary(output, geometry, tolerance):
    simplified = geometry.simplify(tolerance, preserve_topology=True)
    parts = sorted(polygons(simplified), key=lambda part: part.area, reverse=True)
    anchor = polylabel(parts[0], tolerance=0.0005)
    rings = []
    for index, part in enumerate(parts):
        if index == 0 or part.area >= tolerance ** 2:
            rings.append(part.exterior)
            rings.extend(ring for ring in part.interiors if Polygon(ring).area >= tolerance ** 2)

    output.write(struct.pack('>ffH', anchor.x, anchor.y, len(rings)))
    for ring in rings:
        points = list(ring.coords)[:-1]
        output.write(struct.pack('>H', len(points)))
        for x, y in points:
            output.write(struct.pack('>ff', x, y))


def project(x, y):
    return (x - 121) * LONGITUDE_SCALE, 25.5 - y


def build(zip_path, output_path):
    townships = read_townships(zip_path)
    counties = {}
    for line in (RAW_DIR / 'cwa_forecast_regions.tsv').read_text(encoding='utf-8').splitlines():
        if not line or line.startswith('#'):
            continue
        county, town, _, _ = line.split('\t')
        geometry = townships[county, town].intersection(TAIWAN_AREA)
        counties.setdefault(county, {})[town] = transform(project, geometry)

    output = io.BytesIO()
    output.write(struct.pack('>IH', 0x54574131, len(counties)))
    for county, towns in counties.items():
        write_name(output, county)
        write_boundary(output, unary_union(list(towns.values())), tolerance=0.0011)
        output.write(struct.pack('>H', len(towns)))
        for town, geometry in towns.items():
            write_name(output, town)
            write_boundary(output, geometry, tolerance=0.00027)
    output_path.write_bytes(output.getvalue())
    print(f'{len(counties)} counties, {sum(map(len, counties.values()))} townships, {output.tell():,} bytes')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('zip', type=Path)
    parser.add_argument('--output', type=Path, default=RAW_DIR / 'taiwan_region_boundaries.bin')
    args = parser.parse_args()
    build(args.zip, args.output)
