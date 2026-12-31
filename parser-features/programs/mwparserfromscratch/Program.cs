// The probes of runs.py with MwParserFromScratch: see ../README.md. What it shares with the adapter
// is ../../parsers/mwparserfromscratch/Lines.cs.
using System.Text.Json.Nodes;
using Asked;
using MwParserFromScratch;
using MwParserFromScratch.Nodes;

var parser = new WikitextParser();

Template CallOf(Wikitext page, JsonNode asked)
{
    // As plain text, a name is without the comments that stand in it.
    var title = MwParserUtility.NormalizeTitle((string)asked["call"]!);
    return page.EnumDescendants().OfType<Template>()
        .FirstOrDefault(one => MwParserUtility.NormalizeTitle(one.Name.ToPlainText()) == title)
        ?? throw new NotFoundException();
}

// The blanks around a value are in the value, so the new one gets them too.
static string WithBlanks(string value, Wikitext? old)
{
    var was = $"{old}";
    return was.Trim() == ""
        ? value
        : was[..^was.TrimStart().Length] + value + was[was.TrimEnd().Length..];
}

string Changed(JsonNode asked)
{
    var page = parser.Parse((string)asked["text"]!);
    var call = CallOf(page, asked);
    foreach (var (name, value) in asked["set"]?.AsObject() ?? [])
    {
        call.Arguments.SetValue(
            name, parser.Parse(WithBlanks((string)value!, call.Arguments[name]?.Value)));
    }
    foreach (var name in asked["remove"]?.AsArray() ?? [])
    {
        call.Arguments.SetValue((string)name!, null);
    }
    return page.ToString();
}

Lines.Serve(_ => { }, (asked, said) =>
{
    Wikitext Page() => parser.Parse((string)asked["text"]!);
    switch ((string)asked["row"]!)
    {
        case "read":
            var value = CallOf(Page(), asked).Arguments[(string)asked["name"]!]?.Value;
            said["value"] = value?.ToString();
            break;
        case "change" or "stays":
            said["text"] = Changed(asked);
            break;
        case "tree":
            said["tree"] = new Elements(parser).Of(Page());
            break;
        case "tables":
            said["tables"] = Listed.Tables(Page());
            break;
        case "lists":
            said["lists"] = Listed.Lists(Page());
            break;
        case var row:
            said["cannot"] = row;
            break;
    }
}, "program");

class Elements(WikitextParser parser)
{
    public JsonArray Of(Node node)
    {
        var found = new JsonArray();
        Add(node, found);
        return found;
    }

    void Add(Node node, JsonArray around)
    {
        if (Element(node) is var (kind, name))
        {
            var inside = new JsonArray();
            around.Add(new JsonObject { ["kind"] = kind, ["name"] = name, ["children"] = inside });
            around = inside;
        }
        foreach (var child in node.EnumChildren())
        {
            Add(child, around);
        }
        if (node is ParserTag tag && Lines.HasWikitext(tag))
        {
            Add(parser.Parse(tag.Content!), around);
        }
    }

    /// <summary>Bold text is no element for it: it has a node for the marks where it begins and
    /// where it ends, of which the first is taken.</summary>
    static (string, string?)? Element(Node node) => node switch
    {
        Template one => ("template", one.Name.ToString()),
        ArgumentReference one => ("parameter", one.Name.ToString()),
        ParserTag one => ("tag", one.Name),
        Comment => ("comment", null),
        Heading one => ("heading", one.Level.ToString()),
        WikiLink one => ("link", $"{one.Target}"),
        Table => ("table", null),
        HtmlTag { Name: "table" } => ("table", null),
        HtmlTag { Name: "b" } => ("bold", null),
        FormatSwitch { SwitchBold: true } one when Begins(one) => ("bold", null),
        _ => null,
    };

    static bool Begins(FormatSwitch mark) =>
        mark.ParentNode!.EnumChildren().TakeWhile(one => one != mark).OfType<FormatSwitch>()
            .Count(one => one.SwitchBold) % 2 == 0;
}

/// <summary>The cells and items of a page, those of wikitext and those of HTML.</summary>
static class Listed
{
    static bool Is(Node node, params string[] names) =>
        node is HtmlTag tag && names.Contains(tag.Name.ToLowerInvariant());

    static bool IsTable(Node node) => node is Table || Is(node, "table");

    /// <summary>The first nodes below that are asked for, not those in another table.</summary>
    static IEnumerable<Node> Below(Node node, Func<Node, bool> asked) =>
        node.EnumChildren().SelectMany(child =>
            asked(child) ? [child] : IsTable(child) ? [] : Below(child, asked));

    static JsonArray Texts(IEnumerable<string> texts) =>
        new(texts.Select(text => (JsonNode)text).ToArray());

    static JsonNode Rows(Node table) => new JsonArray(
        Below(table, one => one is TableRow || Is(one, "tr")).Select(row => (JsonNode)Texts(
            Below(row, one => one is TableCell || Is(one, "td", "th")).Select(cell => cell switch
            {
                TableCell one => $"{one.Content}",
                HtmlTag one => $"{one.Content}",
                _ => "",
            }))).ToArray());

    public static JsonArray Tables(Node page) =>
        new(page.EnumDescendants().Where(IsTable).Select(Rows).ToArray());

    /// <summary>A line of preformatted text and a rule are items for the parser too.</summary>
    const string Marks = "*#:;";

    static string KindOf(ListItem item) => item.Prefix[^1] switch
    {
        '#' => "ol", ';' => "dt", ':' => "dd", _ => "ul",
    };

    public static JsonArray Lists(Node page)
    {
        var found = new JsonArray();
        void Walk(Node node, int level, string kind)
        {
            if (Is(node, "ul", "ol"))
            {
                (level, kind) = (level + 1, ((HtmlTag)node).Name.ToLowerInvariant());
            }
            if (node is ListItem item && Marks.Contains(item.Prefix[0]))
            {
                var text = string.Concat(item.Inlines);
                found.Add(new JsonArray(KindOf(item), item.Prefix.Length, text));
            }
            if (Is(node, "li"))
            {
                var own = ((HtmlTag)node).Content?.EnumChildren()
                    .SelectMany(line => line.EnumChildren()).Where(one => !Is(one, "ul", "ol"));
                found.Add(new JsonArray(kind, level, string.Concat(own ?? [])));
            }
            foreach (var child in node.EnumChildren())
            {
                Walk(child, level, kind);
            }
        }
        Walk(page, 0, "ul");
        return found;
    }
}
