"""Refresh the app's Material Symbols Rounded subset from Google's upstream TTF."""

import argparse
from io import BytesIO
from pathlib import Path

from fontTools import subset
from fontTools.merge import Merger
from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont


DESTINATION = Path(__file__).resolve().parents[1] / "app/src/main/res/font/material_symbols_rounded.ttf"
REQUIRED_SYMBOLS = {
    0xE887: "help",
    0xE8B5: "schedule",
    0xEFD9: "airplane_ticket",
    0xF31E: "wand_stars",
    0xF3F1: "transit_ticket",
}


def main():
    # Keep the current coverage and explicitly include the settings and ticket symbols
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, help="Google's full Material Symbols Rounded variable TTF")
    arguments = parser.parse_args()
    with TTFont(DESTINATION) as current, TTFont(arguments.source) as source:
        existing = set(current.getBestCmap())
        additions = set(REQUIRED_SYMBOLS) - existing
        if not additions:
            return
        missing = additions - source.getBestCmap().keys()
        if missing:
            parser.error("Source is missing " + ", ".join(f"U+{code:04X}" for code in sorted(missing)))
        axes = {axis.axisTag: axis.defaultValue for axis in source["fvar"].axes}
        axes["wght"] = current["OS/2"].usWeightClass
        font = instantiateVariableFont(source, axes)
        subsetter = subset.Subsetter()
        subsetter.populate(unicodes=additions)
        subsetter.subset(font)
        additions_subset = BytesIO()
        font.save(additions_subset)
    merged = Merger().merge([DESTINATION, additions_subset])
    if not (existing | additions) <= merged.getBestCmap().keys():
        parser.error("Merging the fonts changed their Unicode coverage")
    merged.save(DESTINATION)


if __name__ == "__main__":
    main()
