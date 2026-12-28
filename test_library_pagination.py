"""Synthetic library endpoint tests. No real library or credentials are read."""
import json, tempfile, threading, unittest, urllib.error, urllib.parse, urllib.request
from pathlib import Path
from unittest.mock import patch
import bridge

def book(n):
    return {"id":format(n,"064x"),"name":"Synthetic book "+str(n),"type":"epub",
        "author":"not public here","folderId":"private","size":12345,"scope":"user"}

class LibraryPaginationTests(unittest.TestCase):
    def test_paginated_library_preserves_reduced_metadata(self):
        cursor="opaque+_=/next"
        with patch.object(bridge,"api",side_effect=[
            {"data":[book(i) for i in range(200)],"nextCursor":cursor},
            {"data":[book(i) for i in range(200,253)],"nextCursor":None},
        ]) as api:
            first=bridge.dispatch("GET","/v1/books")
            self.assertEqual(len(first["data"]),200);self.assertTrue(first["more"])
            self.assertEqual(first["nextCursor"],cursor)
            api.assert_called_once_with("/documents?limit=200&sort=opened&direction=desc")
            second=bridge.dispatch("POST","/v1/books/page",{"cursor":cursor})
            self.assertEqual(len(second["data"]),53);self.assertFalse(second["more"])
            self.assertIsNone(second["nextCursor"])
            self.assertEqual(len({r["id"] for r in first["data"]+second["data"]}),253)
            for row in first["data"]+second["data"]:self.assertEqual(set(row),{"id","name","type"})
            url=urllib.parse.urlsplit(api.call_args.args[0])
            self.assertEqual(url.path,"/documents")
            self.assertEqual(urllib.parse.parse_qs(url.query),{"limit":["200"],"sort":["opened"],"direction":["desc"],"cursor":[cursor]})
    def test_search_and_cursor_delimiters_are_single_encoded_values(self):
        cursor="next&sort=author#private?limit=1%2F"
        query="Caf\u00e9 \u6b66\u70bc &search=wrong #filename"
        with patch.object(bridge,"api",return_value={"data":[],"nextCursor":None}) as api:
            bridge.dispatch("POST","/v1/books/page",{"cursor":cursor,"q":query,"search":"library","limit":17})
            url=urllib.parse.urlsplit(api.call_args.args[0])
            self.assertEqual((url.scheme,url.netloc,url.path,url.fragment),("","","/documents",""))
            self.assertEqual(urllib.parse.parse_qs(url.query),{"limit":["17"],"sort":["opened"],"direction":["desc"],
                "cursor":[cursor],"q":[query],"search":["library"]})
            bridge.dispatch("POST","/v1/books/page",{"q":"x"*512,"search":"filename","limit":1})
            params=urllib.parse.parse_qs(urllib.parse.urlsplit(api.call_args.args[0]).query)
            self.assertEqual(params["q"],["x"*512]);self.assertEqual(params["search"],["filename"])
    def test_bad_requests_never_touch_upstream(self):
        requests=[None,[],{"unknown":True},{"limit":0},{"limit":201},{"limit":True},{"limit":"2"},
            {"cursor":1},{"cursor":{}},{"cursor":""},{"cursor":"x"*1025},{"cursor":"\nforward"},
            {"cursor":" trailing "},{"cursor":"\ud800"},{"cursor":"\u6b66"*342},
            {"q":None},{"q":"x"*513},{"q":"hidden\nheader"},{"q":"\ud800"},{"search":"author"},{"search":[]},{"search":None}]
        with patch.object(bridge,"api") as api:
            for body in requests:
                with self.subTest(body=repr(body)):
                    with self.assertRaises(bridge.APIError) as err:bridge.dispatch("POST","/v1/books/page",body)
                    self.assertEqual(err.exception.status,400)
            api.assert_not_called()
    def test_invalid_upstream_cursor_withholds_cursor_but_keeps_partial(self):
        with patch.object(bridge,"api") as api:
            for cursor in ({"private":"not a cursor"},1,"x"*1025,"a\nb"," leading"):
                api.return_value={"data":[book(1)],"nextCursor":cursor}
                result=bridge.dispatch("GET","/v1/books")
                self.assertTrue(result["more"]);self.assertIsNone(result["nextCursor"])
            for cursor in (None,""):
                api.return_value={"data":[book(1)],"nextCursor":cursor}
                result=bridge.dispatch("GET","/v1/books")
                self.assertFalse(result["more"]);self.assertIsNone(result["nextCursor"])
    def test_invalid_rows_and_oversized_upstream_page(self):
        valid=book(1);changed={**book(2),"name":"Missing?"};bad_name={**book(3),"name":"bad\nname"}
        with patch.object(bridge,"api",return_value={"data":[valid,None,{"id":"bad","name":"wrong","type":"epub"},bad_name,
            {**book(4),"type":{}},{**book(5),"name":"\ud800"},changed],"nextCursor":None}) as api:
            result=bridge.dispatch("GET","/v1/books")
            self.assertEqual([r["id"] for r in result["data"]],[valid["id"],changed["id"]])
            api.return_value={"data":[book(1),book(2)],"nextCursor":None}
            with self.assertRaises(bridge.APIError) as err:bridge.dispatch("POST","/v1/books/page",{"limit":1})
            self.assertEqual(err.exception.status,502)
            api.return_value={"data":"not a list","nextCursor":None}
            with self.assertRaises(bridge.APIError) as err:bridge.dispatch("GET","/v1/books")
            self.assertEqual(err.exception.status,502)
    def test_actual_http_page_requires_pairing_and_no_url_query(self):
        with tempfile.TemporaryDirectory() as d,patch.object(bridge,"STATE",Path(d)),patch.object(bridge,"api",return_value={"data":[book(1)],"nextCursor":None}) as api:
            server=bridge.http.server.ThreadingHTTPServer(("127.0.0.1",0),bridge.Handler)
            thread=threading.Thread(target=server.serve_forever,daemon=True);thread.start()
            base="http://127.0.0.1:"+str(server.server_port)
            body=json.dumps({"q":"a & b","search":"library"}).encode()
            try:
                request=lambda suffix,auth: urllib.request.Request(base+suffix,data=body,
                    headers={"Authorization":auth,"Content-Type":"application/json"})
                with self.assertRaises(urllib.error.HTTPError) as err:urllib.request.urlopen(request("/v1/books/page",""),timeout=3)
                self.assertEqual(err.exception.code,401);api.assert_not_called()
                auth="Bearer "+bridge.key()
                with self.assertRaises(urllib.error.HTTPError) as err:urllib.request.urlopen(request("/v1/books/page?cursor=unknown",auth),timeout=3)
                self.assertEqual(err.exception.code,400);api.assert_not_called()
                with urllib.request.urlopen(request("/v1/books/page",auth),timeout=3) as response:
                    self.assertEqual(len(json.load(response)["data"]),1)
                api.assert_called_once()
            finally:
                server.shutdown();server.server_close();thread.join()

if __name__=="__main__":unittest.main()
