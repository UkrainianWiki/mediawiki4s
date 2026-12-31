// Answers the cases about trees with MwParserFromScratch, by the protocol of ../README.md.
using System.Text.Json.Nodes;
using Asked;
using MwParserFromScratch;
using MwParserFromScratch.Nodes;

const string File = "6";

var parser = new WikitextParser();

Lines.Serve(first =>
{
    var query = first["site"]!["query"]!;
    string[] Texts(JsonNode? list) => list!.AsArray().Select(one => (string)one!).ToArray();
    var functions = Texts(query["functionhooks"]).Concat(Texts(query["variables"]))
        .ToHashSet(StringComparer.OrdinalIgnoreCase);
    var file = query["namespaces"]![File]!;
    parser.Options = new WikitextParserOptions
    {
        WithLineInfo = true,
        ParserTags = Texts(query["extensiontags"]).Select(tag => tag.Trim('<', '>'))
            .Concat(["includeonly", "noinclude", "onlyinclude"]).ToArray(),
        ImageNamespaceNames = query["namespacealiases"]!.AsArray()
            .Where(one => one!["id"]!.ToString() == File).Select(one => (string)one!["alias"]!)
            .Concat([(string)file["name"]!, (string)file["canonical"]!]).ToArray(),
        MagicTemplateNames = query["magicwords"]!.AsArray()
            .Where(one => functions.Contains((string)one!["name"]!))
            .SelectMany(one => Texts(one!["aliases"]).Select(alias => new MagicTemplateNameInfo(
                alias.TrimEnd(':'), (bool?)one["case-sensitive"] ?? false))).ToArray(),
    };
}, (asked, said) =>
{
    switch ((string)asked["want"]!)
    {
        case "tree":
            var text = (string)asked["text"]!;
            var page = parser.Parse(text);
            said["tree"] = new Reader(parser).Read(page, new Places(text, 0));
            said["back"] = page.ToString() == text;
            // A category and a link to another language are links as any other to it.
            said["lacks"] = new JsonArray("category", "language");
            break;
        case var want:
            said[want == "text" ? "failed" : "cannot"] = want;
            break;
    }
}, "adapter");

/// <summary>The places of a text, a part of the page from `start`, in characters: the parser tells
/// lines, and in them units of UTF-16.</summary>
class Places(string text, int start)
{
    readonly int[] lines = text.Select((one, at) => (one, at)).Where(pair => pair.one == '\n')
        .Select(pair => pair.at + 1).Prepend(0).ToArray();

    public int Unit(int line, int position) => lines[line] + position;

    public int At(int unit) => start + text[..unit].EnumerateRunes().Count();

    /// <summary>The places of the text that stands in a tag.</summary>
    public Places Inside(string part, int unit) => new(part, At(unit));

    public (int From, int Until) Of(IWikitextLineInfo node) =>
        (Unit(node.StartLineNumber, node.StartLinePosition),
            Unit(node.EndLineNumber, node.EndLinePosition));
}

/// <summary>Reads the elements of the parser's tree.</summary>
class Reader(WikitextParser parser)
{
    readonly JsonArray found = [];

    public JsonArray Read(Node node, Places places)
    {
        if (Element(node) is { } one)
        {
            var (from, until) = places.Of(node);
            one["at"] = new JsonArray(places.At(from), places.At(until));
            found.Add(one);
        }
        foreach (var child in node.EnumChildren())
        {
            Read(child, places);
        }
        if (node is ParserTag tag && Lines.HasWikitext(tag))
        {
            var written = tag.ToString();
            var end = $"</{tag.ClosingTagName ?? tag.Name}{tag.ClosingTagTrailingWhitespace}>";
            var before = written.Length - end.Length - tag.Content!.Length;
            var inside = places.Inside(tag.Content, places.Of(tag).From + before);
            Read(parser.Parse(tag.Content), inside);
        }
        return found;
    }

    static JsonObject? Element(Node node) => node switch
    {
        Template one => Call(one),
        ArgumentReference one => new()
        {
            ["kind"] = "parameter", ["name"] = one.Name.ToString(),
            ["default"] = one.DefaultValue?.ToString(),
        },
        ParserTag { Name: var name } when IsOfPreprocessor(name) => new()
        {
            ["kind"] = name.ToLowerInvariant(),
        },
        ParserTag one => new()
        {
            ["kind"] = "tag", ["name"] = one.Name,
            ["content"] = one.TagStyle == TagStyle.SelfClosing ? null : one.Content ?? "",
        },
        Comment => new() { ["kind"] = "comment" },
        Heading one => new()
        {
            ["kind"] = "heading", ["level"] = one.Level, ["title"] = string.Concat(one.Inlines),
        },
        WikiLink one => new() { ["kind"] = "link", ["target"] = $"{one.Target}" },
        WikiImageLink one => new() { ["kind"] = "file", ["target"] = one.Target.ToString() },
        _ => null,
    };

    static bool IsOfPreprocessor(string name) =>
        name.ToLowerInvariant() is "includeonly" or "noinclude" or "onlyinclude";

    /// <summary>What stands behind the colon of a function is its first argument for the parser,
    /// and a part of the name for MediaWiki, which counts those behind it from 1.</summary>
    static JsonObject Call(Template call)
    {
        var inName = call.IsMagicWord && call.Arguments.Count > 0;
        var args = new JsonArray();
        var place = 0;
        foreach (var (number, one) in call.Arguments.EnumNameArgumentPairs().Skip(inName ? 1 : 0))
        {
            place += one.Name == null ? 1 : 0;
            var name = one.Name?.ToString() ?? (inName ? $"{place}" : number);
            args.Add(new JsonObject
            {
                ["name"] = name, ["value"] = one.Value.ToString(),
                ["place"] = one.Name == null,
            });
        }
        return new()
        {
            ["kind"] = "template", ["args"] = args,
            ["name"] = inName ? $"{call.Name}:{call.Arguments.First()}" : call.Name.ToString(),
        };
    }
}
